"""SQLite persistence for a single local library. All connections are short lived."""
from contextlib import closing, contextmanager
import json
import os
from pathlib import Path
import sqlite3
from tempfile import TemporaryDirectory
from uuid import uuid4

from quietreader.domain.models import Settings
from quietreader.persistence.atomic import retry_busy


FILENAME = "quietreader.sqlite3"
BACKUP_NAME = "quietreader.backup.sqlite3"
_APPLICATION_ID = 0x51524452  # QRDR
_SCHEMA_VERSION = 1

# Old versions could evict books from the catalog but retain their notes and
# reading data. Do not require a matching book row for these recoverable records.
_SCHEMA = """
CREATE TABLE session (
    singleton INTEGER PRIMARY KEY CHECK (singleton = 1),
    revision TEXT NOT NULL, origin TEXT NOT NULL, shelf_generation TEXT,
    last_book TEXT NOT NULL, last_browse_dir TEXT NOT NULL, last_update_check INTEGER NOT NULL
);
CREATE TABLE settings (name TEXT PRIMARY KEY, value NOT NULL);
CREATE TABLE windows (name TEXT PRIMARY KEY, x INTEGER, y INTEGER, width INTEGER, height INTEGER);
CREATE TABLE books (
    book_id TEXT PRIMARY KEY, ordinal INTEGER NOT NULL,
    path TEXT NOT NULL, title TEXT NOT NULL, author TEXT, encoding TEXT, last_read TEXT,
    source_path TEXT, title_override TEXT, sha256 TEXT, stable_id INTEGER,
    reading_chapter TEXT, reading_progress REAL, extra TEXT
);
CREATE TABLE positions (book_id TEXT PRIMARY KEY, section_id TEXT NOT NULL, offset INTEGER NOT NULL);
CREATE TABLE bookmarks (
    book_id TEXT NOT NULL, ordinal INTEGER NOT NULL,
    section_id TEXT NOT NULL, offset INTEGER NOT NULL, label TEXT NOT NULL,
    note TEXT NOT NULL, created TEXT NOT NULL, PRIMARY KEY (book_id, ordinal)
);
CREATE TABLE history (
    direction TEXT NOT NULL, book_id TEXT NOT NULL, book_order INTEGER NOT NULL,
    ordinal INTEGER NOT NULL, section_id TEXT NOT NULL, offset INTEGER NOT NULL,
    PRIMARY KEY (direction, book_id, ordinal)
);
CREATE TABLE term_notes (
    book_id TEXT NOT NULL, ordinal INTEGER NOT NULL, term TEXT NOT NULL, note TEXT NOT NULL,
    created TEXT NOT NULL, PRIMARY KEY (book_id, ordinal)
);
CREATE TABLE term_aliases (
    book_id TEXT NOT NULL, term_index INTEGER NOT NULL, ordinal INTEGER NOT NULL,
    alias TEXT NOT NULL, PRIMARY KEY (book_id, term_index, ordinal),
    FOREIGN KEY (book_id, term_index) REFERENCES term_notes(book_id, ordinal) ON DELETE CASCADE
);
"""
_BOOK_FIELDS = (
    "path", "title", "author", "encoding", "last_read", "source_path", "title_override",
    "sha256", "stable_id", "reading_chapter", "reading_progress",
)
_HISTORY = ("jump_history", "forward_history")


class UnsupportedDatabase(ValueError):
    """An unrelated database or a newer schema must never be replaced."""


class StaleState(ValueError):
    """The library changed after this reader loaded it."""


@contextmanager
def _connect(path, mode="rw"):
    uri = Path(path).resolve().as_uri() + "?mode=" + mode
    with closing(sqlite3.connect(uri, uri=True, timeout=0.4, isolation_level=None)) as conn:
        conn.execute("PRAGMA trusted_schema=OFF")
        conn.execute("PRAGMA foreign_keys=ON")
        conn.execute("PRAGMA synchronous=FULL")
        yield conn


def _check_format(conn):
    if (conn.execute("PRAGMA application_id").fetchone()[0] != _APPLICATION_ID
            or conn.execute("PRAGMA user_version").fetchone()[0] != _SCHEMA_VERSION):
        raise UnsupportedDatabase()


def _check_integrity(conn):
    _check_format(conn)
    if (conn.execute("PRAGMA quick_check").fetchall() != [("ok",)]
            or conn.execute("PRAGMA foreign_key_check").fetchone() is not None):
        raise ValueError("Invalid SQLite library")


def _book_values(row, ordinal):
    # Preserve extension fields from old catalogs even when this UI does not use them.
    extra = {k: v for k, v in row.items() if k != "id" and (k not in _BOOK_FIELDS or v is None)}
    return (row["id"], ordinal, *(row.get(key) for key in _BOOK_FIELDS),
            json.dumps(extra, ensure_ascii=False) if extra else None)


def _write_books(conn, old, current):
    if old == current:
        return
    previous = {row["id"]: (i, row) for i, row in enumerate(old)}
    ids = {row["id"] for row in current}
    if len(ids) != len(current):
        raise ValueError("Duplicate book ID")
    conn.executemany("DELETE FROM books WHERE book_id=?", [(key,) for key in previous.keys() - ids])
    conn.executemany(
        "INSERT OR REPLACE INTO books VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?)",
        (_book_values(row, i) for i, row in enumerate(current) if previous.get(row["id"]) != (i, row)),
    )


def _write_records(conn, old, state):
    for table in ("positions", "bookmarks", "term_notes"):
        before, after = old.get(table, {}), state[table]
        if before is after:
            continue
        for key in before.keys() - after.keys():
            conn.execute(f"DELETE FROM {table} WHERE book_id=?", (key,))
        for key, records in after.items():
            if records == before.get(key):
                continue
            if table == "positions":
                conn.execute("INSERT OR REPLACE INTO positions VALUES (?,?,?)",
                             (key, records["section_id"], records["offset"]))
            elif table == "bookmarks":
                conn.execute("DELETE FROM bookmarks WHERE book_id=?", (key,))
                conn.executemany(
                    "INSERT INTO bookmarks VALUES (?,?,?,?,?,?,?)",
                    ((key, i, r["section_id"], r["offset"], r["label"], r["note"], r["created"])
                     for i, r in enumerate(records)),
                )
            else:
                conn.execute("DELETE FROM term_notes WHERE book_id=?", (key,))
                conn.executemany(
                    "INSERT INTO term_notes VALUES (?,?,?,?,?)",
                    ((key, i, r["term"], r["note"], r["created"]) for i, r in enumerate(records)),
                )
                conn.executemany(
                    "INSERT INTO term_aliases VALUES (?,?,?,?)",
                    ((key, i, j, alias) for i, r in enumerate(records)
                     for j, alias in enumerate(r["aliases"])),
                )

    for direction in _HISTORY:
        before, after = old.get(direction, {}), state[direction]
        if before == after and list(before) == list(after):
            continue
        conn.execute("DELETE FROM history WHERE direction=?", (direction,))
        conn.executemany(
            "INSERT INTO history VALUES (?,?,?,?,?,?)",
            ((direction, key, rank, i, r["section_id"], r["offset"])
             for rank, (key, rows) in enumerate(after.items()) for i, r in enumerate(rows)),
        )


def _write(conn, old, state, origin, revision):
    if old.get("settings") != state["settings"]:
        conn.execute("DELETE FROM settings")
        conn.executemany("INSERT INTO settings VALUES (?,?)", state["settings"].items())
    for name in ("window", "moyu_window"):
        if old.get(name) != state[name]:
            conn.execute("DELETE FROM windows WHERE name=?", (name,))
            if state[name]:
                conn.execute("INSERT INTO windows VALUES (?,?,?,?,?)", (name, *state[name]))
    _write_books(conn, old.get("books", []), state["books"])
    _write_records(conn, old, state)
    conn.execute(
        "INSERT OR REPLACE INTO session VALUES (1,?,?,?,?,?,?)",
        (revision, origin, state.get("shelf_generation"), state["last_book"],
         state["last_browse_dir"], state["last_update_check"]),
    )


def _read(conn):
    session = conn.execute("SELECT * FROM session WHERE singleton=1").fetchone()
    if session is None:
        raise ValueError("Missing library session")
    _, revision, origin, generation, last_book, browse, last_check = session
    settings = dict(conn.execute("SELECT name,value FROM settings"))
    for key, value in Settings().to_dict().items():
        if isinstance(value, bool) and key in settings:
            settings[key] = bool(settings[key])
    bounds = {name: rect for name, *rect in conn.execute("SELECT name,x,y,width,height FROM windows")}
    state = {
        "version": 1, "settings": settings, "last_book": last_book,
        "last_browse_dir": browse, "last_update_check": last_check,
        "window": bounds["window"], "moyu_window": bounds.get("moyu_window"),
        "books": [], "positions": {}, "bookmarks": {}, "term_notes": {},
        "jump_history": {}, "forward_history": {},
    }
    if generation is not None:
        state["shelf_generation"] = generation
    for book_id, _, *values, extra in conn.execute("SELECT * FROM books ORDER BY ordinal"):
        row = json.loads(extra) if extra else {}
        row["id"] = book_id
        for key, value in zip(_BOOK_FIELDS, values, strict=True):
            if value is not None:
                row[key] = bool(value) if key == "stable_id" else value
        state["books"].append(row)
    for key, section, offset in conn.execute("SELECT * FROM positions"):
        state["positions"][key] = {"section_id": section, "offset": offset}
    for key, _, section, offset, label, note, created in conn.execute(
            "SELECT * FROM bookmarks ORDER BY book_id, ordinal"):
        state["bookmarks"].setdefault(key, []).append(
            dict(section_id=section, offset=offset, label=label, note=note, created=created)
        )
    for direction, key, _, _, section, offset in conn.execute(
            "SELECT * FROM history ORDER BY direction, book_order, ordinal"):
        if direction not in _HISTORY:
            raise ValueError("Invalid navigation history")
        state[direction].setdefault(key, []).append(dict(section_id=section, offset=offset))
    for key, index, term, note, created in conn.execute("SELECT * FROM term_notes ORDER BY book_id, ordinal"):
        rows = state["term_notes"].setdefault(key, [])
        if index != len(rows):
            raise ValueError("Invalid term index")
        rows.append(dict(term=term, note=note, created=created, aliases=[]))
    for key, index, _, alias in conn.execute("SELECT * FROM term_aliases ORDER BY book_id, term_index, ordinal"):
        state["term_notes"][key][index]["aliases"].append(alias)
    return state, revision, origin


def load(path, *, read_only=False):
    with _connect(path, "ro" if read_only else "rw") as conn, conn:
        conn.execute("BEGIN")
        _check_integrity(conn)
        return _read(conn)


def create(path: Path, state: dict, origin: str, *, before_publish=None):
    """Build, commit and independently reopen a staging DB before publishing it."""
    if path.exists():
        raise FileExistsError(path)
    path.parent.mkdir(parents=True, exist_ok=True)
    revision = uuid4().hex
    with TemporaryDirectory(prefix=".quietreader-sqlite-", dir=path.parent) as staging:
        candidate = Path(staging) / FILENAME
        with _connect(candidate, "rwc") as conn, conn:
            conn.executescript(_SCHEMA)
            conn.execute("BEGIN IMMEDIATE")
            conn.execute(f"PRAGMA application_id={_APPLICATION_ID}")
            conn.execute(f"PRAGMA user_version={_SCHEMA_VERSION}")
            _write(conn, {}, state, origin, revision)
        check, token, source = load(candidate, read_only=True)
        if (check != state or token != revision or source != origin
                or any(list(check[d]) != list(state[d]) for d in _HISTORY)):
            raise ValueError("SQLite migration did not round-trip")
        if before_publish is not None:
            before_publish()
        # Both operations fail if another writer has already published the target.
        if os.name == "nt":
            retry_busy(os.rename, candidate, path)
        else:
            os.link(candidate, path)
    return revision


def save(path, revision, old, state):
    next_revision = uuid4().hex
    with _connect(path) as conn, conn:
        conn.execute("BEGIN IMMEDIATE")
        _check_format(conn)
        row = conn.execute("SELECT revision,origin FROM session WHERE singleton=1").fetchone()
        if not row or row[0] != revision:
            raise StaleState()
        _write(conn, old, state, row[1], next_revision)
    return next_revision


def backup(path: Path, destination: Path):
    """Publish only a complete, consistent SQLite snapshot."""
    def check_busy(status, remaining, total):
        # The backup API otherwise retries locked sources indefinitely on the UI thread.
        if status in (sqlite3.SQLITE_BUSY, sqlite3.SQLITE_LOCKED):
            raise sqlite3.OperationalError("Library is busy")

    if destination.is_symlink():
        raise UnsupportedDatabase()
    if destination.exists():
        with _connect(destination, "ro") as existing:
            _check_format(existing)
    with TemporaryDirectory(prefix=".quietreader-backup-", dir=path.parent) as staging:
        candidate = Path(staging) / BACKUP_NAME
        with _connect(path, "ro") as source, _connect(candidate, "rwc") as target:
            _check_format(source)
            source.backup(target, progress=check_busy, sleep=0.02)
            _check_integrity(target)
        retry_busy(os.replace, candidate, destination)
