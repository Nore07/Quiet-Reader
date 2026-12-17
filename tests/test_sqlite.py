"""The real SQLite file, including transaction failures and restart behaviour."""
from contextlib import closing
from copy import deepcopy
import sqlite3

import pytest

from quietreader.persistence import database
from quietreader.persistence.store import initial_state


def sample_state():
    state = initial_state()
    state.update(
        books=[
            dict(id="b", title="同名", path="C:/书架/b.txt", source_path="C:/其他/b.txt",
                 title_override="自定义", author="作者", encoding="utf-8", last_read="today",
                 reading_chapter="第一章", reading_progress=0.25, sha256="a" * 64, stable_id=True),
            dict(id="a", title="同名", path="C:/书架/a.txt"),
        ],
        positions={"b": {"section_id": "one", "offset": 19}},
        last_book="b", last_browse_dir="D:/中文", last_update_check=345,
        window=[-12, 110, 780, 462], moyu_window=[44, 55, 330, 72],
        bookmarks={"b": [dict(section_id="one", offset=12, label="第一章", note="标记", created="now")]},
        term_notes={
            "b": [dict(term="树", note="绿🌲", aliases=["青松", "松"], created="1"),
                  dict(term="花", note="粉", aliases=[], created="2")],
            "missing": [dict(term="旧书", note="待找回", aliases=[], created="")],
        },
        jump_history={"b": [dict(section_id="one", offset=2)], "a": [dict(section_id="x", offset=1)]},
        forward_history={"b": [dict(section_id="two", offset=8), dict(section_id="one", offset=4)]},
        shelf_generation="book-move",
    )
    return state


def test_sqlite_is_relational_and_ordered(tmp_path):
    path = tmp_path / "中文 #1.sqlite3"
    first = sample_state()
    revision = database.create(path, first, "json")
    assert path.read_bytes().startswith(b"SQLite format 3\0")
    with closing(sqlite3.connect(path)) as sql:
        assert sql.execute("PRAGMA integrity_check").fetchall() == [("ok",)]
        assert not sql.execute("PRAGMA foreign_key_check").fetchall()
        assert sql.execute("SELECT book_id FROM books ORDER BY ordinal").fetchall() == [("b",), ("a",)]
        assert sql.execute("SELECT offset FROM positions WHERE book_id='b'").fetchone() == (19,)
        assert sql.execute("SELECT note FROM bookmarks").fetchone() == ("标记",)
        assert sql.execute("SELECT alias FROM term_aliases ORDER BY ordinal").fetchall() == [("青松",), ("松",)]
    loaded, actual, origin = database.load(path)
    assert actual == revision and origin == "json"
    assert loaded == first
    assert list(loaded["jump_history"]) == ["b", "a"]


def test_sqlite_saves_only_changed_groups_and_checks_for_stale_writers(tmp_path):
    path = tmp_path / "reader.db"
    initial = sample_state()
    revision = database.create(path, initial, "new")
    second = deepcopy(initial)
    second["positions"]["b"]["offset"] += 8
    second["jump_history"]["b"] = second["jump_history"].pop("b")
    with closing(sqlite3.connect(path)) as sql:
        for operation in ("INSERT", "DELETE", "UPDATE"):
            sql.execute(f"""CREATE TRIGGER guard_{operation} BEFORE {operation} ON term_notes
                            BEGIN SELECT RAISE(ABORT,'unchanged term written'); END""")
    second_revision = database.save(path, revision, initial, second)
    loaded, actual, _ = database.load(path)
    assert loaded == second and actual == second_revision != revision
    assert list(loaded["jump_history"]) == ["a", "b"]
    with pytest.raises(database.StaleState):
        database.save(path, revision, initial, initial)
    assert database.load(path)[0] == second


def test_one_transaction_for_all_tables(tmp_path):
    path = tmp_path / "reader.db"
    old = sample_state()
    first = database.create(path, old, "new")
    next_state = deepcopy(old)
    next_state["books"].reverse()
    next_state["positions"]["b"]["offset"] = 600
    next_state["bookmarks"].clear()
    next_state["term_notes"]["b"][1]["aliases"] = ["新词"]
    next_state["shelf_generation"] = "new"
    with closing(sqlite3.connect(path)) as sql:
        sql.execute("""CREATE TRIGGER full_disk BEFORE INSERT ON term_aliases
                       BEGIN SELECT RAISE(ABORT,'out of disk'); END""")
    with pytest.raises(sqlite3.IntegrityError):
        database.save(path, first, old, next_state)
    assert database.load(path) == (old, first, "new")
    with closing(sqlite3.connect(path)) as sql:
        sql.execute("DROP TRIGGER full_disk")
    database.save(path, first, old, next_state)
    assert database.load(path)[0] == next_state


def test_deletion_cleans_only_requested_rows(tmp_path):
    path = tmp_path / "reader.db"
    old = sample_state()
    rev = database.create(path, old, "new")
    smaller = initial_state()
    smaller["term_notes"]["missing"] = old["term_notes"]["missing"]
    database.save(path, rev, old, smaller)
    assert database.load(path)[0] == smaller
    with closing(sqlite3.connect(path)) as sql:
        assert sql.execute("SELECT COUNT(*) FROM term_aliases").fetchone()[0] == 0


def test_create_cannot_replace_a_database(tmp_path):
    path = tmp_path / "existing.sqlite3"
    path.write_bytes(b"existing")
    with pytest.raises(FileExistsError):
        database.create(path, sample_state(), "json")
    assert path.read_bytes() == b"existing"


def test_failed_roundtrip_never_publishes(tmp_path, monkeypatch):
    path = tmp_path / "reader.db"
    real = database.load

    def incomplete(*args, **kwargs):
        state, revision, origin = real(*args, **kwargs)
        state["bookmarks"].clear()
        return state, revision, origin

    monkeypatch.setattr(database, "load", incomplete)
    with pytest.raises(ValueError, match="round-trip"):
        database.create(path, sample_state(), "json")
    assert not path.exists()


def test_backup_stays_valid_when_refresh_fails(tmp_path, monkeypatch):
    path = tmp_path / database.FILENAME
    backup = tmp_path / database.BACKUP_NAME
    state = sample_state()
    revision = database.create(path, state, "new")
    database.backup(path, backup)
    assert database.load(backup)[0] == state
    database.save(path, revision, state, initial_state())

    def full_disk(*args):
        raise OSError("simulated full disk")

    monkeypatch.setattr(database, "retry_busy", full_disk)
    with pytest.raises(OSError):
        database.backup(path, backup)
    assert database.load(backup)[0] == state
    assert database.load(path)[0] == initial_state()


def test_future_sqlite_schema_cannot_be_written(tmp_path):
    path = tmp_path / database.FILENAME
    state = sample_state()
    revision = database.create(path, state, "new")
    with closing(sqlite3.connect(path)) as sql:
        sql.execute("PRAGMA user_version=99")
    original = path.read_bytes()
    with pytest.raises(database.UnsupportedDatabase):
        database.load(path)
    with pytest.raises(database.UnsupportedDatabase):
        database.save(path, revision, state, initial_state())
    assert path.read_bytes() == original


def test_backup_will_not_replace_an_unknown_database(tmp_path):
    source = tmp_path / database.FILENAME
    backup = tmp_path / database.BACKUP_NAME
    database.create(source, sample_state(), "new")
    database.backup(source, backup)
    with closing(sqlite3.connect(backup)) as sql:
        sql.execute("PRAGMA user_version=99")
    original = backup.read_bytes()
    with pytest.raises(database.UnsupportedDatabase):
        database.backup(source, backup)
    assert backup.read_bytes() == original
