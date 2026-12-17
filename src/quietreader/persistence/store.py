from copy import deepcopy
from pathlib import Path
import sqlite3
from time import monotonic

from quietreader.domain.models import Settings
from quietreader.library.change import recover_shelf
from quietreader.persistence import database, legacy

VERSION = 1
MAX_BOOKMARKS = 200
MAX_BOOKMARK_NOTE = 1000
MAX_TERM_NOTES = 500
MAX_TERM_TEXT = 60
MAX_TERM_NOTE = 1000
MAX_BOOK_RECORDS = 500  # Per drop, never truncate the catalog.
MAX_BOOK_TITLE_OVERRIDE = 200
MAX_JUMP_HISTORY = 30
MAX_JUMP_HISTORY_BOOKS = 100


def normalize_term_text(raw: str) -> str:
    if not isinstance(raw, str):
        return ""
    cleaned = " ".join(raw.replace("\x00", "").split())
    return cleaned[:MAX_TERM_TEXT].strip()


def normalize_term_aliases(raw, *, primary: str = "") -> list[str]:
    if isinstance(raw, str):
        raw = (
            raw.replace("；", ";")
            .replace("\r\n", "\n")
            .replace("\r", "\n")
            .replace("\n", ";")
            .split(";")
        )
    if not isinstance(raw, (list, tuple)):
        return []
    seen = {normalize_term_text(primary).casefold()} if primary else set()
    aliases = []
    for value in raw:
        alias = normalize_term_text(value)
        key = alias.casefold()
        if alias and key not in seen:
            seen.add(key)
            aliases.append(alias)
    return aliases


def term_name_variants(record: dict) -> list[str]:
    if not isinstance(record, dict):
        return []
    primary = normalize_term_text(record.get("term", ""))
    if not primary:
        return []
    return [primary, *normalize_term_aliases(record.get("aliases", []), primary=primary)]


def normalize_term_note(raw: str) -> str:
    if not isinstance(raw, str):
        return ""
    cleaned = raw.replace("\x00", "").replace("\r\n", "\n").replace("\r", "\n").strip()
    return cleaned[:MAX_TERM_NOTE].strip()


def initial_state():
    return {
        "version": VERSION,
        "settings": Settings().to_dict(),
        "books": [],
        "positions": {},
        "bookmarks": {},
        "jump_history": {},
        "forward_history": {},
        "term_notes": {},
        "last_book": "",
        "last_browse_dir": "",
        "last_update_check": 0,
        "window": [100, 100, 1000, 760],
        "moyu_window": None,
    }


_READ_ERRORS = (OSError, sqlite3.Error, ValueError, TypeError, KeyError, IndexError, OverflowError, RecursionError)

_MIGRATION_ERROR = "旧版数据未能完整迁移，原文件已保留。本次只读，请检查文件和剩余空间后重启。"
_BUSY = "数据库暂时无法访问。本次只读，请关闭占用它的程序后重启。"
_INVALID_DB = "数据库无法读取。本次只读，请备份整个数据目录后检查数据库。"
_BACKUP_MODE = "主数据库不可用，正在只读查看数据库备份。请先备份整个数据目录。"
_UNSUPPORTED = "保存数据来自不支持的版本。已保护原文件，本次不会保存更改。"
_CHANGED = "书库已被其他程序更改。为保护数据，已停止写入，请重启阅读器。"


def _same(key, before, after):
    if key in ("jump_history", "forward_history") and list(before) != list(after):
        return False
    return before == after


def _snapshot(state, saved):
    # Reuse immutable groups for unchanged data, especially large collections of
    # notes. A failed write never advances this independent committed snapshot.
    result = {}
    for name, value in state.items():
        if name in saved and _same(name, saved[name], value):
            result[name] = saved[name]
        elif name == "term_notes":
            result[name] = {k: [legacy.term(r) for r in rows] for k, rows in value.items() if rows}
        elif name == "bookmarks":
            result[name] = {}
            for key, rows in value.items():
                items = []
                for row in rows:
                    if not isinstance(row, dict) or type(row.get("offset")) is not int or row["offset"] < 0:
                        continue
                    item = legacy.bookmark(row)
                    if len(item["note"]) > MAX_BOOKMARK_NOTE and item not in saved[name].get(key, []):
                        item["note"] = item["note"][:MAX_BOOKMARK_NOTE]
                    items.append(item)
                if items:
                    result[name][key] = items
        elif name in ("jump_history", "forward_history"):
            result[name] = {key: deepcopy(rows) for key, rows in value.items() if rows}
        else:
            result[name] = deepcopy(value)
    return result


class StateStore:
    """Keep the UI model in memory and commit changed groups in a single transaction."""

    def __init__(self, directory: Path):
        directory = Path(directory)
        self.path = directory / database.FILENAME
        self.backup = directory / database.BACKUP_NAME
        self.warning = ""
        self.read_only = False
        self.term_notes_warning = ""
        self.term_notes_read_only = False
        self.save_error = ""
        self.migrated = False
        self.origin = ""
        self.state = initial_state()
        self._revision = ""
        self._backup_revision = ""
        self._last_backup = monotonic()
        self._saved = {}
        try:
            if self.path.is_symlink() or self.backup.is_symlink():
                self._protect(_INVALID_DB)
                return
            if self.path.exists():
                if not self.path.stat().st_size:
                    raise ValueError("Empty database")
                self.state, self._revision, self.origin = database.load(self.path)
            elif self.backup.exists():
                # Do not resurrect pre-upgrade JSON when an established library
                # is missing. The user may have deliberately removed annotations.
                self._open_backup()
                return
            elif any(self.path.with_name(self.path.name + suffix).exists()
                     for suffix in ("-journal", "-wal", "-shm")):
                self._protect(_INVALID_DB)
                return
            else:
                self._initialize(directory)
                if self.read_only:
                    return
        except database.UnsupportedDatabase:
            self._protect(_UNSUPPORTED)
            return
        except (OSError, sqlite3.OperationalError):
            self._protect(_BUSY)
            return
        except _READ_ERRORS:
            self._open_backup()
            return

        try:
            recover_shelf(directory, self.state.get("shelf_generation"))
        except (OSError, TypeError, ValueError, RecursionError, RuntimeError):
            self._protect("书架操作未能恢复，请备份数据目录并检查文件。")
            return
        self._saved = deepcopy(self.state)
        if not self.backup.exists():
            self.refresh_backup()

    def _protect(self, message):
        self.read_only = self.term_notes_read_only = True
        self.warning = self.term_notes_warning = self.save_error = message

    def _initialize(self, directory):
        def check_source():
            if legacy.source_stamp(directory) != original or self.backup.exists():
                raise legacy.LegacyError("Library changed while converting")

        try:
            original = legacy.source_stamp(directory)
            self.origin = legacy.read(directory, self.state)
            self._revision = database.create(self.path, self.state, self.origin, before_publish=check_source)
        except _READ_ERRORS:
            self._protect(_MIGRATION_ERROR)
            return
        self.migrated = self.origin != "new"
        if self.origin == "json-backup":
            self.warning = "部分旧数据已从 JSON 备份迁入。原文件已保留，请核对书架和词条。"

    def _open_backup(self):
        try:
            self.state, self._revision, self.origin = database.load(self.backup, read_only=True)
        except _READ_ERRORS:
            self._protect(_INVALID_DB)
        else:
            self._protect(_BACKUP_MODE)

    def refresh_backup(self):
        if self.read_only or self._backup_revision == self._revision:
            return False
        try:
            database.backup(self.path, self.backup)
        except _READ_ERRORS:
            # The live transaction is already durable. A failed backup must not
            # trigger a shelf-file rollback against the committed catalog.
            self.warning = "数据库已保存，但更新备份失败。请检查可用空间和文件权限。"
            return False
        self._backup_revision = self._revision
        self._last_backup = monotonic()
        return True

    def save(self):
        if self.read_only:
            self.save_error = self.warning
            return False
        self.save_error = ""
        try:
            state = _snapshot(self.state, self._saved)
            changed = {name for name, value in state.items()
                       if name not in self._saved or not _same(name, self._saved[name], value)}
            if not changed:
                return True
            revision = database.save(self.path, self._revision, self._saved, state)
        except database.StaleState:
            self._protect(_CHANGED)
            return False
        except database.UnsupportedDatabase:
            self._protect(_UNSUPPORTED)
            return False
        except _READ_ERRORS:
            self.save_error = "保存失败，请检查用户数据目录的权限和可用空间。"
            return False

        refresh = bool(changed & {"term_notes", "bookmarks", "shelf_generation"})
        if "books" in changed and len(state["books"]) != len(self._saved["books"]):
            refresh = True
        self._revision, self._saved = revision, state
        if refresh or monotonic() - self._last_backup >= 300:
            self.refresh_backup()
        return True
