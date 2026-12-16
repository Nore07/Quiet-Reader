"""Reversible shelf operations coordinated with the catalog's commit marker."""
import json
from pathlib import Path
from uuid import uuid4

from quietreader.library.shelf import BOOKSHELF_DIR, SUPPORTED_SUFFIXES, ShelfError
from quietreader.library.imports import fingerprint
from quietreader.persistence.atomic import replace_bytes


def _path(root, relative):
    part = Path(relative)
    if part.anchor or len(part.parts) not in (1, 2) or ".." in part.parts:
        raise ValueError("invalid shelf path")
    if len(part.parts) == 2 and part.suffix.lower() not in SUPPORTED_SUFFIXES:
        raise ValueError("invalid shelf file")
    target = root / part
    if (target.is_symlink() or target.is_junction() or target.parent.is_symlink()
            or target.parent.is_junction() or not target.resolve().is_relative_to(root.resolve())):
        raise ValueError("invalid shelf location")
    return target


def recover_shelf(directory, committed):
    """Reverse only uncommitted renames of the same file, never overwrite a replacement."""
    journal = directory / "shelf.pending.json"
    if not journal.exists():
        return
    root = directory / BOOKSHELF_DIR
    if root.is_symlink() or root.is_junction() or journal.stat().st_size > 16 * 1024 * 1024:
        raise ValueError("invalid shelf journal")
    data = json.loads(journal.read_bytes())
    if not isinstance(data, dict) or not data.get("token") or not isinstance(data.get("moves"), list):
        raise ValueError("invalid shelf journal")
    if data["token"] != committed:
        for old, new, identity in reversed(data["moves"]):
            source, target = _path(root, old), _path(root, new)
            if source == target and source.name == target.name:
                continue
            if source.exists() and source != target:
                if source.stat().st_ino != identity:
                    raise ShelfError("书籍原位置已被占用，无法自动恢复。")
                continue
            if not target.exists() or target.stat().st_ino != identity:
                raise ShelfError("书架文件已改变，无法自动恢复。")
            target.rename(source)
    journal.unlink()


class ShelfChange:
    """Stage only managed files. Purge confirmed removals after the state is durable."""

    def __init__(self, shelf, records):
        self.shelf = shelf
        self.root = shelf.root
        self.journal = shelf.data_directory / "shelf.pending.json"
        self.token = uuid4().hex
        self.moves = []
        self.copies = []
        self.created = []
        self.started = False
        self.removals = []
        self.empty_dirs = []
        self.reserved = {Path(row["path"]) for row in records}
        self.digests = {Path(row["path"]): row.get("sha256") for row in records}

    def rename(self, source, target):
        self.moves.append((source, target, source.stat().st_ino))
        self.reserved.add(target)

    def move(self, path, category):
        source, managed = self.shelf._managed_source(path)
        folder = self.shelf.category_path(category)
        if managed and folder.resolve() == source.parent:
            return source
        if source.suffix.lower() not in SUPPORTED_SUFFIXES:
            raise ShelfError("书架只支持 TXT、EPUB 和 PDF 文件。")
        target = self.shelf._unique_path(folder, source.name, self.reserved)
        if managed:
            self.rename(source, target)
        else:
            self.reserved.add(target)
            self.copies.append((source, target))
        return target

    def remove(self, path):
        source, managed = self.shelf._managed_source(path)
        if not managed:
            return
        expected = self.digests.get(source)
        if expected and fingerprint(source) != expected:
            raise ShelfError("书架副本内容已改变，已取消移除以保护新文件。")
        # Leave the folder in place until commit so rollback needs only renames.
        staged = self.shelf._unique_path(
            self.shelf.unclassified, f".removed-{self.token}-{len(self.removals)}{source.suffix}",
            self.reserved,
        )
        self.rename(source, staged)
        self.removals.append((staged, source.stat().st_ino))

    def apply(self):
        if self.root.is_junction() or self.root.is_symlink() or self.journal.exists():
            raise ShelfError("书架操作尚未恢复，请重启阅读器。")
        self.shelf.ensure_layout()
        moves = [[str(a.relative_to(self.root)), str(b.relative_to(self.root)), ino]
                 for a, b, ino in self.moves]
        for a, b, _ in moves:
            _path(self.root, a)
            _path(self.root, b)
        payload = json.dumps({"token": self.token, "moves": moves}).encode()
        if len(payload) > 16 * 1024 * 1024:
            raise ShelfError("书架操作过大，请分批处理。")
        replace_bytes(self.journal, payload)
        self.started = True
        for source, target, ino in self.moves:
            if (target.exists() and source != target) or source.stat().st_ino != ino:
                raise ShelfError("书架文件已改变，无法自动恢复。")
            source.rename(target)
        for source, target in self.copies:
            self.shelf._copy_atomic(source, target)
            self.created.append((target, target.stat().st_ino))

    def rollback(self):
        if not self.started:
            return
        recover_shelf(self.shelf.data_directory, None)
        for path, identity in self.created:
            if path.exists() and path.stat().st_ino == identity:
                self.shelf.remove_book(path)

    def finish(self):
        for path, identity in self.removals:
            if path.stat().st_ino != identity:
                raise ShelfError("书架文件已改变，无法自动恢复。")
            self.shelf.remove_book(path)
        for folder in self.empty_dirs:
            folder.rmdir()
        self.journal.unlink()
