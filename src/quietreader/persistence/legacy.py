"""Read-only bridge for QuietReader's v0/v1 state and v0/v1/v2 term files."""
import json
from pathlib import Path

from quietreader.domain.models import Settings
from quietreader.library.shelf import BOOKSHELF_DIR
from quietreader.persistence.atomic import retry_busy


# The last JSON release capped each file at 16 MiB. Allow larger older, valid
# libraries without letting a broken file consume an unbounded amount of RAM.
_MAX_LEGACY_BYTES = 64 * 1024 * 1024
STATE_FILES = ("state.json", "state.backup.json")
TERM_NOTES_FILES = ("term_notes.json", "term_notes.backup.json", "term_notes.rollback.json")


class LegacyError(ValueError):
    """A source cannot safely be converted. Leave every original untouched."""


def source_stamp(directory: Path):
    """Detect files being copied into the directory while migration is running."""
    stamp = {}
    for name in (*STATE_FILES, *TERM_NOTES_FILES, "shelf.pending.json"):
        try:
            info = (directory / name).lstat()
        except FileNotFoundError:
            continue
        stamp[name] = (info.st_ino, info.st_size, info.st_mtime_ns)
    return stamp


def _unique_object(pairs):
    value = {}
    for key, item in pairs:
        if key in value:
            raise LegacyError("Duplicate key in legacy library")
        value[key] = item
    return value


def _document(path, versions):
    if path.is_symlink():
        raise LegacyError("Unsupported legacy file")
    try:
        size = path.stat().st_size
    except FileNotFoundError:
        return None
    if size > _MAX_LEGACY_BYTES:
        raise LegacyError("Unsupported legacy file")
    value = json.loads(retry_busy(path.read_bytes), object_pairs_hook=_unique_object)
    if not isinstance(value, dict):
        raise LegacyError("Invalid document")
    version = value.get("version", 0)
    if type(version) is not int or version not in versions:
        raise LegacyError("Unsupported version")
    return value


def read_state_file(path):
    """Apply the same validation before rebasing paths in a staged copy."""
    return _document(path, (0, 1))


def _primary(directory, name, versions):
    broken = False
    try:
        value = _document(directory / f"{name}.json", versions)
    except (json.JSONDecodeError, UnicodeError):
        value, broken = None, True
    if value is not None:
        return value, False
    # Permission errors, future schemas and malformed records must not be
    # mistaken for permission to import an older, incomplete snapshot.
    backup = _document(directory / f"{name}.backup.json", versions)
    if broken and backup is None:
        raise LegacyError("No usable backup")
    return backup, backup is not None


def _string(raw, *, required=False):
    if not isinstance(raw, str) or (required and (not raw or "\x00" in raw)):
        raise LegacyError("Invalid text field")
    return raw


def _position(raw):
    if not isinstance(raw, dict) or type(raw.get("offset")) is not int or raw["offset"] < 0:
        raise LegacyError("Invalid reading position")
    return dict(section_id=_string(raw.get("section_id"), required=True), offset=raw["offset"])


def bookmark(raw):
    return dict(**_position(raw), label=_string(raw.get("label", raw["section_id"])),
                note=_string(raw.get("note", "")), created=_string(raw.get("created", "")))


def term(raw):
    if not isinstance(raw, dict):
        raise LegacyError("Invalid term note")
    aliases = raw.get("aliases", [])
    if isinstance(aliases, str):
        aliases = [s.strip() for s in aliases.replace("；", ";").split(";") if s.strip()]
    if not isinstance(aliases, list):
        raise LegacyError("Invalid term aliases")
    return dict(term=_string(raw.get("term"), required=True), note=_string(raw.get("note")),
                created=_string(raw.get("created", "")), aliases=[_string(a) for a in aliases])


def _groups(raw, convert):
    if not isinstance(raw, dict):
        raise LegacyError("Invalid annotation mapping")
    result = {}
    for key, rows in raw.items():
        _string(key, required=True)
        if not isinstance(rows, list):
            raise LegacyError("Invalid annotation list")
        if rows:
            result[key] = [convert(r) for r in rows]
    return result


def _read_state(document, state):
    books = document.get("books", [])
    positions = document.get("positions", {})
    if not isinstance(books, list) or not isinstance(positions, dict):
        raise LegacyError("Invalid library mapping")
    ids = set()
    for book in books:
        if not isinstance(book, dict):
            raise LegacyError("Invalid book")
        key = _string(book.get("id"), required=True)
        _string(book.get("path"), required=True)
        _string(book.get("title"))
        if key in ids:
            raise LegacyError("Duplicate book ID")
        ids.add(key)
    state["books"] = books
    state["positions"] = {_string(k, required=True): _position(r) for k, r in positions.items()}
    state["bookmarks"] = _groups(document.get("bookmarks", {}), bookmark)
    state["term_notes"] = _groups(document.get("term_notes", {}), term)
    for key in ("jump_history", "forward_history"):
        state[key] = _groups(document.get(key, {}), _position)
    state["settings"] = Settings.from_dict(document.get("settings")).to_dict()
    for key in ("last_book", "last_browse_dir", "shelf_generation"):
        if key in document:
            state[key] = _string(document[key])
    check = document.get("last_update_check")
    if type(check) is int and check >= 0:
        state["last_update_check"] = check
    for name in ("window", "moyu_window"):
        rect = document.get(name)
        if (isinstance(rect, list) and len(rect) == 4
                and all(type(n) is int and abs(n) < 100000 for n in rect)
                and rect[2] > 0 and rect[3] > 0):
            state[name] = rect


def _merge_notes(separate, inline):
    # The sidecar is newer. Keep additional inline notes, including conflicting
    # text, and merge aliases for equivalent copies of the same note.
    for key, rows in inline.items():
        target = separate.setdefault(key, [])
        existing = {(r["term"], r["note"]): r for r in target}
        for row in rows:
            duplicate = existing.get((row["term"], row["note"]))
            if duplicate is None:
                target.append(row)
            else:
                for alias in row["aliases"]:
                    if alias not in duplicate["aliases"]:
                        duplicate["aliases"].append(alias)
    return separate


def read(directory: Path, state: dict):
    """Populate a fresh state. An exception prevents creation of the live DB."""
    primary, from_backup = _primary(directory, "state", (0, 1))
    if primary is not None:
        _read_state(primary, state)
    notes, notes_from_backup = _primary(directory, "term_notes", (0, 1, 2))
    rollback = directory / "term_notes.rollback.json"
    if primary is None and ((notes is not None and (directory / BOOKSHELF_DIR).is_dir())
                            or (directory / "shelf.pending.json").exists()):
        raise LegacyError("Missing the legacy catalog")
    committed = _string((primary or {}).get("notes_generation", ""))
    # In 1.0.1 the main file was the commit point. Resolve the pair in
    # memory, leaving the legacy rollback file and both JSON files alone.
    if _string((notes or {}).get("generation", "")) != committed:
        previous = _document(rollback, (0, 1, 2))
        if previous is None or previous.get("generation", "") != committed:
            raise LegacyError("Unmatched term files")
        notes = previous
    if notes is not None:
        if "term_notes" not in notes:
            raise LegacyError("Missing term mapping")
        current = _groups(notes["term_notes"], term)
        state["term_notes"] = _merge_notes(current, state["term_notes"])
    if from_backup or notes_from_backup:
        return "json-backup"
    return "json" if primary is not None or notes is not None else "new"
