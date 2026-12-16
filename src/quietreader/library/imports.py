"""Prepare a batch off the UI thread. Only the GUI thread commits catalog records."""
from dataclasses import dataclass, field
from hashlib import file_digest
from pathlib import Path
from uuid import uuid4

from quietreader.content import local
from quietreader.library.shelf import SUPPORTED_SUFFIXES, ShelfError


def fingerprint(path):
    with Path(path).open("rb") as stream:
        return file_digest(stream, "sha256").hexdigest()


@dataclass
class Batch:
    added: list = field(default_factory=list)
    created: list = field(default_factory=list)
    copies: list = field(default_factory=list)
    errors: list = field(default_factory=list)
    cancelled: bool = False

    def discard(self, shelf):
        for path, identity, digest in self.copies:
            try:
                if (path.stat().st_ino == identity and shelf.is_managed(path)
                        and fingerprint(path) == digest):
                    shelf.remove_book(path)
            except (OSError, ShelfError):
                # Never touch a changed or external file.
                continue


def prepare_books(shelf, records, paths, cancel, progress):
    result = Batch()
    by_path = {Path(row["path"]): row for row in records}
    by_source = {}
    for row in records:
        if row.get("source_path"):
            by_source.setdefault(Path(row["source_path"]), []).append(row)

    for index, source in enumerate(paths, 1):
        if cancel.is_set():
            result.cancelled = True
            break
        try:
            path = Path(source).expanduser().resolve(strict=True)
            if not path.is_file() or path.suffix.lower() not in SUPPORTED_SUFFIXES:
                raise ShelfError("请选择 TXT、EPUB 或 PDF 文件。")
            size = path.stat().st_size
            if size > local.MAX_FILE:
                raise ShelfError("文件超过 64 MiB，当前版本暂不支持。")
            if not size:
                raise ShelfError("这个文件是空的。")
            digest = fingerprint(path)
            existing = by_path.get(path)
            if existing and shelf.is_managed(path):
                if existing.get("sha256", digest) != digest:
                    raise ShelfError("书架副本内容已改变，请先恢复原书，或从其他目录导入新书。")
                result.added.append(existing)
                continue
            duplicate = next((
                row for row in by_source.get(path, ())
                if shelf.is_managed(row["path"])
                and row.get("sha256", digest) == digest and fingerprint(row["path"]) == digest
            ), None)
            if duplicate:
                result.added.append(duplicate)
                continue
            title = path.stem
            if path.suffix.lower() == ".epub":
                title = local.read_epub_title(path) or title
            managed = shelf.add_book(path, reserved=by_path)
            if managed != path:
                result.copies.append((managed, managed.stat().st_ino, digest))
            record = {
                "id": uuid4().hex, "stable_id": True, "sha256": digest,
                "path": str(managed), "source_path": str(path),
                "title": title, "author": "", "last_read": "",
                "encoding": {".epub": "EPUB", ".pdf": "PDF"}.get(path.suffix.lower(), "auto"),
            }
            result.created.append(record)
            result.added.append(record)
            by_path[managed] = record
            by_source.setdefault(path, []).append(record)
        except (OSError, RuntimeError, ValueError) as error:
            result.errors.append(str(error) if isinstance(error, (ShelfError, local.ImportError))
                                 else "书籍文件不存在或无法访问。")
        finally:
            progress(index)
    return result
