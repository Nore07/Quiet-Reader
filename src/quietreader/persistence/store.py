from copy import deepcopy
import json
import os
from pathlib import Path
from uuid import uuid4

from quietreader.domain.models import Settings
from quietreader.persistence.atomic import replace_bytes, retry_busy
from quietreader.library.change import recover_shelf

VERSION = 1
TERM_NOTES_VERSION = 2
MAX_BOOKMARKS = 200
MAX_BOOKMARK_NOTE = 1000
MAX_TERM_NOTES = 500
MAX_TERM_TEXT = 60
MAX_TERM_NOTE = 1000
MAX_TERM_NOTES_BYTES = 16 * 1024 * 1024
MAX_TERM_NOTES_BYTES_MIB = MAX_TERM_NOTES_BYTES // (1024 * 1024)
MAX_STATE_BYTES = 16 * 1024 * 1024
MAX_BOOK_RECORDS = 500  # Per drop, never truncate the catalog.
MAX_SECTION_ID = 65535 + 32  # EPUB archive path plus prefix and chunk index.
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


def _clean_books(raw):
    clean = []
    for book in raw:
        if not isinstance(book, dict) or not all(
            isinstance(book.get(key), str) for key in ("id", "path", "title")
        ):
            continue
        row = dict(book)
        override = row.get("title_override")
        if isinstance(override, str) and len(override) <= MAX_BOOK_TITLE_OVERRIDE:
            override = " ".join(override.split())
            if override:
                row["title_override"] = override
            else:
                row.pop("title_override", None)
        else:
            row.pop("title_override", None)
        clean.append(row)
    return clean


def _clean_bookmarks(raw):
    if not isinstance(raw, dict):
        return {}
    clean = {}
    remaining = MAX_BOOKMARKS
    for book_id, records in raw.items():
        if remaining <= 0:
            break
        if not isinstance(book_id, str) or not book_id or len(book_id) > 100 or not isinstance(records, list):
            continue
        rows = []
        for record in records:
            if remaining <= 0:
                break
            if not isinstance(record, dict):
                continue
            section_id = record.get("section_id")
            offset = record.get("offset")
            label = record.get("label")
            note = record.get("note", "")
            created = record.get("created", "")
            if (
                not isinstance(section_id, str) or not section_id or len(section_id) > MAX_SECTION_ID
                or type(offset) is not int or not 0 <= offset <= 100_000_000
                or not isinstance(label, str) or not label
                or not isinstance(note, str) or not isinstance(created, str)
            ):
                continue
            rows.append({
                "section_id": section_id,
                "offset": offset,
                "label": label[:160],
                "note": note[:MAX_BOOKMARK_NOTE],
                "created": created[:40],
            })
            remaining -= 1
        if rows:
            clean[book_id] = rows
    return clean


def _clean_jump_history(raw):
    if not isinstance(raw, dict):
        return {}
    clean = {}
    recent_books = list(raw.items())[-MAX_JUMP_HISTORY_BOOKS:]
    for book_id, records in recent_books:
        if not isinstance(book_id, str) or not book_id or len(book_id) > 100 or not isinstance(records, list):
            continue
        rows = []
        for record in records[-MAX_JUMP_HISTORY:]:
            if not isinstance(record, dict):
                continue
            section_id = record.get("section_id")
            offset = record.get("offset")
            if (
                not isinstance(section_id, str) or not section_id or len(section_id) > MAX_SECTION_ID
                or type(offset) is not int or not 0 <= offset <= 100_000_000
            ):
                continue
            rows.append({"section_id": section_id, "offset": offset})
        if rows:
            clean[book_id] = rows
    return clean


def _clean_term_notes(raw):
    if not isinstance(raw, dict):
        return {}
    clean = {}
    for book_id, records in raw.items():
        if (
            not isinstance(book_id, str)
            or not book_id
            or "\x00" in book_id
            or len(book_id) > 100
            or not isinstance(records, list)
        ):
            continue
        rows = []
        raw_aliases_by_row = []
        seen_primary = set()
        for record in records:
            if len(rows) >= MAX_TERM_NOTES:
                break
            if not isinstance(record, dict):
                continue
            raw_term = record.get("term")
            raw_note = record.get("note")
            created = record.get("created", "")
            if (
                not isinstance(raw_term, str)
                or not isinstance(raw_note, str)
                or not isinstance(created, str)
            ):
                continue
            term = normalize_term_text(raw_term)
            note = normalize_term_note(raw_note)
            if not term or not note:
                continue
            key = term.casefold()
            if key in seen_primary:
                continue
            seen_primary.add(key)
            rows.append({
                "term": term,
                "note": note,
                "created": created.replace("\x00", "")[:40],
                "aliases": [],
            })
            raw_aliases_by_row.append(record.get("aliases", []))
        reserved_names = set(seen_primary)
        seen_aliases = set()
        for row, raw_aliases in zip(rows, raw_aliases_by_row):
            aliases = []
            for alias in normalize_term_aliases(raw_aliases, primary=row["term"]):
                key = alias.casefold()
                if key in reserved_names or key in seen_aliases:
                    continue
                seen_aliases.add(key)
                aliases.append(alias)
            row["aliases"] = aliases
        if rows:
            clean[book_id] = rows
    return clean


def _merge_term_notes(primary: dict, fallback: dict) -> dict:
    merged = _clean_term_notes(primary)
    for book_id, rows in _clean_term_notes(fallback).items():
        target = merged.setdefault(book_id, [])
        seen = {
            name.casefold()
            for item in target
            for name in term_name_variants(item)
        }
        for row in rows:
            if len(target) >= MAX_TERM_NOTES:
                break
            names = term_name_variants(row)
            keys = {name.casefold() for name in names}
            if keys & seen:
                continue
            seen.update(keys)
            target.append(dict(row))
    return merged


def _encode(payload: dict) -> bytes:
    return json.dumps(payload, ensure_ascii=False, indent=2).encode("utf-8")


def _notes_payload(notes: dict, generation: str) -> dict:
    return {"version": TERM_NOTES_VERSION, "generation": generation, "term_notes": notes}


def _term_notes_payload_size(raw: dict) -> int:
    return len(_encode(_notes_payload(_clean_term_notes(raw), "0" * 32)))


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


class StateStore:
    """Single GUI-thread writer; unknown future versions are never overwritten."""
    def __init__(self, directory: Path):
        self.path = Path(directory) / "state.json"
        self.backup = self.path.with_suffix(".backup.json")
        self.term_notes_path = Path(directory) / "term_notes.json"
        self.term_notes_backup = self.term_notes_path.with_suffix(".backup.json")
        self.warning = ""
        self.read_only = False
        self.term_notes_warning = ""
        self.term_notes_read_only = False
        self.state = initial_state()
        self.pending = self.path.parent / "term_notes.rollback.json"
        self.save_error = ""
        self._saved_notes = {}
        self._notes_generation = ""
        self._rewrite_notes = False
        try:
            self._recover_pair()
        except (ValueError, TypeError, RecursionError, OSError):
            self.warning = "未能恢复上次保存，请备份数据目录并检查文件权限。"
            self.read_only = True
            return
        self._load()
        if not self.read_only:
            try:
                recover_shelf(self.path.parent, self.state.get("shelf_generation"))
            except (OSError, TypeError, ValueError, RecursionError, RuntimeError):
                self.read_only = True
                self.warning = "书架操作未能恢复，请备份数据目录并检查文件。"

    def _recover_pair(self):
        """The main file commits a generation. Undo a sidecar left ahead by a crash."""
        if not self.pending.exists():
            return

        def generation(path, key, limit):
            if not path.exists():
                return ""
            if path.stat().st_size > limit:
                raise ValueError("oversized recovery file")
            value = json.loads(retry_busy(path.read_bytes))
            if not isinstance(value, dict):
                raise ValueError("invalid recovery file")
            return value.get(key, "")

        current = generation(self.path, "notes_generation", MAX_STATE_BYTES)
        notes = generation(self.term_notes_path, "generation", MAX_TERM_NOTES_BYTES)
        if notes and notes != current:
            # Validate the rollback file before replacing any user data.
            generation(self.pending, "generation", MAX_TERM_NOTES_BYTES)
            retry_busy(os.replace, self.pending, self.term_notes_path)
        else:
            self.pending.unlink()

    def _load_term_notes(self, legacy_term_notes: dict):
        loaded = False
        for path in (self.term_notes_path, self.term_notes_backup):
            if not path.exists():
                continue
            try:
                if path.stat().st_size > MAX_TERM_NOTES_BYTES:
                    raise ValueError("term_notes too big")
                value = json.loads(retry_busy(path.read_text, encoding="utf-8"))
                if not isinstance(value, dict):
                    raise ValueError("invalid term_notes schema")
                version = value.get("version", 0)
                if type(version) is not int or version not in (0, 1, TERM_NOTES_VERSION):
                    self.term_notes_read_only = True
                    self.term_notes_warning = "词条标注数据来自不支持的版本。已保护原文件，本次不会保存词条更改。"
                    if not self.warning:
                        self.warning = self.term_notes_warning
                    self.state["term_notes"] = legacy_term_notes
                    return
                raw_notes = value.get("term_notes", {})
                if not isinstance(raw_notes, dict):
                    raise ValueError("invalid term_notes mapping")
                sidecar = _clean_term_notes(raw_notes)
                self.state["term_notes"] = (
                    _merge_term_notes(sidecar, legacy_term_notes) if legacy_term_notes else sidecar
                )
                self._saved_notes = deepcopy(sidecar)
                self._rewrite_notes = path == self.term_notes_backup
                if path == self.term_notes_backup:
                    self.term_notes_warning = "上次保存的词条标注数据损坏，已从备份恢复。"
                    if not self.warning:
                        self.warning = self.term_notes_warning
                    if self.term_notes_path.exists():
                        self.term_notes_path.replace(self.term_notes_path.with_suffix(".damaged.json"))
                loaded = True
                break
            except OSError:
                self.term_notes_read_only = True
                self.term_notes_warning = "词条文件暂时无法访问，已保护原文件，请关闭占用它的程序后重启。"
                self.warning = self.warning or self.term_notes_warning
                self.state["term_notes"] = legacy_term_notes
                return
            except (ValueError, TypeError, RecursionError):
                self.term_notes_warning = "词条标注数据无法读取，已保护原文件，本次不会保存词条更改。"
        if not loaded:
            if self.term_notes_path.exists():
                self.term_notes_read_only = True
                if not self.warning:
                    self.warning = self.term_notes_warning
            self.state["term_notes"] = legacy_term_notes

    def _load(self):
        legacy_term_notes = {}
        loaded_state = False
        for path in (self.path, self.backup):
            if not path.exists():
                continue
            try:
                if path.stat().st_size > MAX_STATE_BYTES:
                    raise ValueError("state too big")
                value = json.loads(retry_busy(path.read_text, encoding="utf-8"))
                if not isinstance(value, dict):
                    raise ValueError("invalid schema")
                version = value.get("version", 0)
                if type(version) is not int or version not in (0, VERSION):
                    self.read_only = True
                    self.warning = "保存数据来自不支持的版本。已保护原文件，本次不会保存更改。"
                    return
                books, positions = value.get("books", []), value.get("positions", {})
                if not isinstance(books, list) or not isinstance(positions, dict):
                    raise ValueError("invalid records")
                clean = initial_state()
                clean["settings"] = Settings.from_dict(value.get("settings")).to_dict()
                clean["books"] = _clean_books(books)
                if isinstance(value.get("shelf_generation"), str):
                    clean["shelf_generation"] = value["shelf_generation"]
                clean["positions"] = {k: p for k, p in positions.items() if isinstance(k, str) and isinstance(p, dict) and isinstance(p.get("section_id"), str) and type(p.get("offset")) is int}
                clean["bookmarks"] = _clean_bookmarks(value.get("bookmarks", {}))
                clean["jump_history"] = _clean_jump_history(value.get("jump_history", {}))
                clean["forward_history"] = _clean_jump_history(value.get("forward_history", {}))
                legacy_term_notes = _clean_term_notes(value.get("term_notes", {}))
                clean["last_book"] = value.get("last_book", "") if isinstance(value.get("last_book", ""), str) else ""
                browse_dir = value.get("last_browse_dir", "")
                if isinstance(browse_dir, str) and "\x00" not in browse_dir and len(browse_dir) <= 4096:
                    clean["last_browse_dir"] = browse_dir
                last_update_check = value.get("last_update_check")
                if type(last_update_check) is int and last_update_check >= 0:
                    clean["last_update_check"] = last_update_check
                bounds = value.get("window")
                if isinstance(bounds, list) and len(bounds) == 4 and all(type(v) is int and abs(v) < 100000 for v in bounds):
                    clean["window"] = bounds
                moyu_bounds = value.get("moyu_window")
                if (
                    isinstance(moyu_bounds, list) and len(moyu_bounds) == 4
                    and all(type(v) is int and abs(v) < 100000 for v in moyu_bounds)
                    and moyu_bounds[2] >= 180 and moyu_bounds[3] > 0
                ):
                    clean["moyu_window"] = moyu_bounds
                self._notes_generation = value.get("notes_generation", "")
                self.state = clean
                if path == self.backup:
                    self.warning = "上次保存数据损坏，已从备份恢复。"
                    # Keep damaged primary out of the backup rotation.
                    self.path.replace(self.path.with_suffix(".damaged.json")) if self.path.exists() else None
                loaded_state = True
                break
            except OSError:
                self.read_only = True
                self.warning = "数据文件暂时无法访问，请关闭占用它的程序后重启。本次不会保存更改。"
                return
            except (ValueError, TypeError, RecursionError):
                self.warning = "保存数据无法读取，已使用默认设置；原文件保留。"
        if not loaded_state and self.path.exists():
            self.read_only = True
        self._load_term_notes(legacy_term_notes)

    @staticmethod
    def _atomic_write_json(path: Path, backup: Path, content: bytes):
        path.parent.mkdir(parents=True, exist_ok=True)
        if path.exists():
            replace_bytes(backup, retry_busy(path.read_bytes))
        replace_bytes(path, content)

    @staticmethod
    def term_notes_fit_storage_limit(term_notes: dict) -> bool:
        try:
            return _term_notes_payload_size(term_notes) <= MAX_TERM_NOTES_BYTES
        except (TypeError, ValueError, UnicodeError, RecursionError):
            return False

    def save(self):
        self.save_error = ""
        if self.read_only:
            self.save_error = self.warning
            return False
        if self.pending.exists():
            try:
                self._recover_pair()
            except (ValueError, TypeError, RecursionError, OSError):
                self.read_only = True
                self.save_error = self.warning = "未能恢复上次保存，请备份数据目录并检查文件权限。"
                return False
        data = dict(self.state, version=VERSION)
        notes = data.pop("term_notes", {})
        dirty = not self.term_notes_read_only and (
            self._rewrite_notes or notes != self._saved_notes
            or (notes and not self.term_notes_path.exists())
        )
        generation = uuid4().hex if dirty else self._notes_generation
        if generation:
            data["notes_generation"] = generation
        if self.term_notes_read_only and notes:
            # Preserve old inline data until a compatible sidecar can be written.
            data["term_notes"] = notes
        state_bytes = _encode(data)
        if len(state_bytes) > MAX_STATE_BYTES:
            self.save_error = "书架和阅读记录超过存储容量，未保存。请备份数据目录。"
            return False
        if not dirty:
            self._atomic_write_json(self.path, self.backup, state_bytes)
            return True

        cleaned = _clean_term_notes(notes)
        notes_bytes = _encode(_notes_payload(cleaned, generation))
        if len(notes_bytes) > MAX_TERM_NOTES_BYTES:
            self.save_error = "词条标注超过存储容量，未保存。"
            return False
        self.path.parent.mkdir(parents=True, exist_ok=True)
        # Keep the last usable sidecar until BOTH replacements have succeeded.
        previous = self.term_notes_path if self.term_notes_path.exists() else self.term_notes_backup
        before = retry_busy(previous.read_bytes) if previous.exists() else _encode(_notes_payload({}, ""))
        replace_bytes(self.pending, before)
        try:
            self._atomic_write_json(self.term_notes_path, self.term_notes_backup, notes_bytes)
            self._atomic_write_json(self.path, self.backup, state_bytes)
        except OSError:
            self._recover_pair()
            raise
        self._saved_notes = deepcopy(notes)
        self._notes_generation = generation
        self._rewrite_notes = False
        try:
            self.pending.unlink()
            if not self.term_notes_backup.exists():
                replace_bytes(self.term_notes_backup, notes_bytes)
        except OSError:
            # Already committed. Recovery can discard a leftover marker next time.
            pass
        return True
