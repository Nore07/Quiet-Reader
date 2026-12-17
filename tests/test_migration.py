"""Synthetic old libraries only. Originals must survive every success and failure."""
from contextlib import closing
from hashlib import sha256
import json
import os
from pathlib import Path
import sqlite3
import subprocess
import sys

import pytest

from quietreader.persistence import database
from quietreader.persistence.data_paths import migrate_legacy_data, remap_relocated_shelf_paths
from quietreader.persistence.store import StateStore


def write(path, payload):
    path.write_text(json.dumps(payload, ensure_ascii=False), encoding="utf-8")
    return path


def legacy(directory, *, version=1, notes_version=2):
    directory.mkdir(exist_ok=True)
    path = directory / "bookshelf" / "旅行" / "旧书.txt"
    path.parent.mkdir(parents=True)
    path.write_text("第一章 春\n山间来信。" * 100, encoding="utf-8")
    key = sha256(str(path.resolve()).casefold().encode()).hexdigest()[:24]
    sid = "txt:0:0"
    state = dict(version=version,
                 settings=dict(font_size=24, close_to_tray=False, language="zh_CN"),
                 books=[dict(id=key, path=str(path), title="旧书", title_override="我的标题",
                             last_read="2025-10-01", reading_chapter="第一章", reading_progress=0.36,
                             author="作者", source_path="D:/已移走/旧书.txt"),
                        dict(id="other", title="同名", path="X:/已离线/旧书.txt")],
                 positions={key: dict(section_id=sid, offset=123), "evicted": dict(section_id="x", offset=9)},
                 bookmarks={key: [dict(section_id=sid, offset=88, label="初见", note="书签🌲", created="昨天"),
                                  dict(section_id=sid, offset=45, label="重逢", note="勿删", created="今天")]},
                 term_notes={key: [dict(term="春", note="旧内嵌说明")]},
                 jump_history={key: [dict(section_id=sid, offset=44)]},
                 forward_history={key: [dict(section_id=sid, offset=211)]},
                 last_book=key, last_browse_dir="D:/目录", last_update_check=100,
                 window=[80, 100, 700, 600], moyu_window=[100, 150, 700, 50])
    sidecar = dict(version=notes_version, term_notes={
        key: [dict(term="松", note="松树", created="原著")],
        "evicted": [dict(term="从前", note="书架中已找不到此书")],
    })
    if notes_version == 2:
        sidecar["term_notes"][key][0]["aliases"] = ["青松", "松木"]
    write(directory / "state.json", state)
    write(directory / "term_notes.json", sidecar)
    return state, sidecar


def originals(directory):
    return {p: p.read_bytes() for p in directory.rglob("*")
            if p.is_file() and p.suffix in (".json", ".txt")}


@pytest.mark.parametrize(("state_version", "term_version"), [(0, 0), (1, 1), (1, 2)])
def test_upgrade_preserves_library_and_doesnt_reimport(tmp_path, state_version, term_version):
    old, terms = legacy(tmp_path, version=state_version, notes_version=term_version)
    key = old["last_book"]
    original_files = originals(tmp_path)
    db = StateStore(tmp_path)
    assert db.path == tmp_path / database.FILENAME
    assert db.migrated and not db.read_only
    assert db.path.read_bytes()[:16] == b"SQLite format 3\0"
    for field in ["books", "positions", "bookmarks", "jump_history", "forward_history",
                  "last_book", "last_browse_dir", "window", "moyu_window", "last_update_check"]:
        assert db.state[field] == old[field], field
    assert db.state["settings"]["font_size"] == 24
    assert db.state["settings"]["close_to_tray"] is False
    notes = db.state["term_notes"]
    assert [r["term"] for r in notes[key]] == ["松", "春"]
    assert notes[key][0]["aliases"] == (["青松", "松木"] if term_version == 2 else [])
    assert notes["evicted"][0]["note"] == terms["term_notes"]["evicted"][0]["note"]
    assert database.load(db.path)[0] == db.state
    assert originals(tmp_path) == original_files
    db.state["bookmarks"].clear()
    db.state["term_notes"].clear()
    db.state["positions"][key]["offset"] = 456
    assert db.save()
    assert originals(tmp_path) == original_files
    reloaded = StateStore(tmp_path)
    assert not reloaded.migrated
    assert reloaded.state["positions"][key]["offset"] == 456
    assert not reloaded.state["bookmarks"] and not reloaded.state["term_notes"]


def test_only_embedded_terms_and_no_version(tmp_path):
    write(tmp_path / "state.json", {"term_notes": {"id": [{"term": "舟", "note": "小船"}]}})
    migrated = StateStore(tmp_path)
    assert migrated.migrated and not migrated.read_only
    assert migrated.state["term_notes"]["id"][0]["note"] == "小船"
    assert not (tmp_path / "term_notes.json").exists()


def test_no_truncation_for_large_legacy_catalog(tmp_path):
    state, notes = legacy(tmp_path)
    state["books"].extend(dict(id=str(i), title=f"书{i}", path=f"book-{i}.txt") for i in range(601))
    state["bookmarks"]["evicted"] = [dict(section_id="x" * 280, offset=i, label=str(i)) for i in range(210)]
    notes["term_notes"]["evicted"] = [dict(term=f"别名{i}", note="说明") for i in range(520)]
    write(tmp_path / "state.json", state)
    write(tmp_path / "term_notes.json", notes)
    migrated = StateStore(tmp_path)
    assert migrated.migrated and not migrated.read_only
    assert len(migrated.state["books"]) == 603
    assert len(migrated.state["term_notes"]["evicted"]) == 520
    assert len(migrated.state["bookmarks"]["evicted"]) == 210
    assert StateStore(tmp_path).state == migrated.state


@pytest.mark.parametrize("name", ["state", "term_notes"])
def test_valid_backup_is_imported_without_modifying_damaged_primary(tmp_path, name):
    state, _ = legacy(tmp_path)
    primary = tmp_path / f"{name}.json"
    primary.rename(tmp_path / f"{name}.backup.json")
    primary.write_text("{", encoding="utf-8")
    before = originals(tmp_path)
    migrated = StateStore(tmp_path)
    assert migrated.migrated and migrated.warning and not migrated.read_only
    assert migrated.state["last_book"] == state["last_book"]
    assert migrated.state["term_notes"][state["last_book"]][0]["aliases"] == ["青松", "松木"]
    assert originals(tmp_path) == before


@pytest.mark.parametrize("name", ["state", "term_notes"])
@pytest.mark.parametrize("bad", ["{", '{"version":999}', '{"version":true}'])
def test_never_commit_a_partial_or_future_library(tmp_path, name, bad):
    state, _ = legacy(tmp_path)
    file = tmp_path / f"{name}.json"
    valid = file.read_bytes()
    file.write_text(bad, encoding="utf-8")
    before = originals(tmp_path)
    store = StateStore(tmp_path)
    assert store.read_only and store.warning and store.save() is False
    assert not (tmp_path / database.FILENAME).exists()
    assert originals(tmp_path) == before
    file.write_bytes(valid)
    assert StateStore(tmp_path).state["last_book"] == state["last_book"]
    assert (tmp_path / database.FILENAME).is_file()


@pytest.mark.parametrize("name", ["books", "positions", "bookmarks", "term_notes"])
def test_bad_item_does_not_turn_into_partial_success(tmp_path, name):
    state, _ = legacy(tmp_path)
    if name == "books":
        state["books"].append(dict(id="missing path"))
    elif name == "positions":
        state[name]["other"] = {"offset": "x"}
    else:
        state[name]["other"] = [None]
    write(tmp_path / "state.json", state)
    before = originals(tmp_path)
    db = StateStore(tmp_path)
    assert db.read_only and not db.path.exists() and db.warning
    assert originals(tmp_path) == before


@pytest.mark.parametrize("completed", [False, True])
def test_recover_interrupted_101_note_pair_without_overwriting_files(tmp_path, completed):
    state, notes = legacy(tmp_path)
    key = state["last_book"]
    prior = dict(version=2, generation="before", term_notes={key: [dict(term="松", note="原说明")]})
    write(tmp_path / "term_notes.rollback.json", prior)
    write(tmp_path / "state.json", dict(state, notes_generation="after" if completed else "before"))
    write(tmp_path / "term_notes.json", dict(notes, generation="after"))
    files = originals(tmp_path)
    db = StateStore(tmp_path)
    assert db.migrated and db.state["term_notes"][key][0]["note"] == ("松树" if completed else "原说明")
    assert originals(tmp_path) == files


def test_partial_copy_with_missing_expected_sidecar_waits_for_complete_files(tmp_path):
    state, notes = legacy(tmp_path)
    write(tmp_path / "state.json", dict(state, notes_generation="expected"))
    (tmp_path / "term_notes.json").rename(tmp_path / "held.json")
    assert StateStore(tmp_path).read_only
    assert not (tmp_path / database.FILENAME).exists()
    write(tmp_path / "term_notes.json", dict(notes, generation="expected"))
    assert StateStore(tmp_path).migrated


def test_updated_source_during_conversion_is_retried_without_a_stale_database(tmp_path, monkeypatch):
    state, _ = legacy(tmp_path)
    old_write = database._write

    def update_legacy(*args):
        old_write(*args)
        state["positions"][state["last_book"]]["offset"] = 4321
        write(tmp_path / "state.json", state)

    with monkeypatch.context() as patch:
        patch.setattr(database, "_write", update_legacy)
        db = StateStore(tmp_path)
        assert db.read_only and not db.path.exists()
    db = StateStore(tmp_path)
    assert db.migrated and db.state["positions"] == state["positions"]


def test_optional_book_properties_from_old_versions_can_be_null(tmp_path):
    state, _ = legacy(tmp_path)
    state["books"][0].update(encoding=None, source_path=None, custom_field="原本的值")
    write(tmp_path / "state.json", state)
    db = StateStore(tmp_path)
    assert db.migrated and not db.read_only
    record = db.state["books"][0]
    assert record["custom_field"] == "原本的值"
    assert db.state["positions"] == state["positions"]
    assert StateStore(tmp_path).state == db.state


@pytest.mark.parametrize("failure", [OSError("disk full"), sqlite3.OperationalError("busy")])
def test_failed_conversion_is_retryable(tmp_path, monkeypatch, failure):
    state, _ = legacy(tmp_path)
    before = originals(tmp_path)

    def fail(*args):
        raise failure

    with monkeypatch.context() as patch:
        patch.setattr(database, "_write_records", fail)
        protected = StateStore(tmp_path)
        assert protected.read_only and not protected.save()
    assert not (tmp_path / database.FILENAME).exists()
    assert originals(tmp_path) == before
    migrated = StateStore(tmp_path)
    assert migrated.migrated and migrated.state["bookmarks"] == state["bookmarks"]


def test_real_legacy_directory_then_portable_relocation(tmp_path):
    old = tmp_path / "historical"
    new = tmp_path / "new"
    state, _ = legacy(old)
    path = Path(state["books"][0]["path"])
    source = old / "书架" / "未分类" / path.name
    source.parent.mkdir(parents=True)
    path.rename(source)
    state["books"][0]["path"] = str(source)
    write(old / "state.json", state)
    before = originals(old)
    assert migrate_legacy_data(old, new)
    db = StateStore(new)
    assert db.migrated
    key = db.state["last_book"]
    assert key == state["last_book"]
    row = db.state["books"][0]
    assert row["id"] == key and Path(row["path"]).read_bytes() == source.read_bytes()
    for name in ["bookmarks", "positions", "jump_history", "forward_history", "term_notes"]:
        assert db.state[name][key]
    assert originals(old) == before
    assert not migrate_legacy_data(old, new)
    moved = tmp_path / "复制的书库"
    new.rename(moved)
    copy = StateStore(moved)
    assert remap_relocated_shelf_paths(copy.state, moved)
    assert copy.save()
    restored = StateStore(moved)
    assert restored.state["last_book"] == key
    assert Path(restored.state["books"][0]["path"]).is_relative_to(moved)
    assert restored.state["term_notes"][key][0]["aliases"] == ["青松", "松木"]


def test_legacy_directory_with_both_shelf_names_preserves_colliding_paths_and_rollback(tmp_path):
    old, new = tmp_path / "old", tmp_path / "new"
    state, notes = legacy(old)
    first = Path(state["books"][0]["path"])
    second = old / "书架" / first.parent.name / first.name
    second.parent.mkdir(parents=True)
    second.write_text("完全不同的书", encoding="utf-8")
    state["books"][1]["path"] = str(second)
    write(old / "state.json", dict(state, notes_generation="saved"))
    write(old / "term_notes.rollback.json", dict(notes, generation="saved"))
    write(old / "term_notes.json", dict(version=2, generation="unfinished", term_notes={}))
    before = originals(old)
    assert migrate_legacy_data(old, new)
    store = StateStore(new)
    assert store.migrated and not store.read_only
    for row, source in zip(store.state["books"], [first, second], strict=True):
        assert Path(row["path"]).is_relative_to(new)
        assert Path(row["path"]).read_bytes() == source.read_bytes()
    assert store.state["term_notes"][state["last_book"]][0]["aliases"] == ["青松", "松木"]
    assert originals(old) == before


@pytest.mark.parametrize("missing", ["state", "wrong-generation", "database"])
def test_incomplete_copy_never_overrides_files_with_a_partial_database(tmp_path, missing):
    state, notes = legacy(tmp_path)
    if missing == "state":
        (tmp_path / "state.json").rename(tmp_path / "held.json")
    elif missing == "database":
        (tmp_path / (database.FILENAME + "-journal")).write_bytes(b"incomplete")
    else:
        write(tmp_path / "state.json", dict(state, notes_generation="one"))
        write(tmp_path / "term_notes.json", dict(notes, generation="two"))
    before = originals(tmp_path)
    store = StateStore(tmp_path)
    assert store.read_only and not store.path.exists() and not store.backup.exists()
    assert originals(tmp_path) == before


@pytest.mark.parametrize("committed", [False, True])
def test_migrate_interrupted_legacy_shelf_move(tmp_path, committed):
    from quietreader.library.change import ShelfChange
    from quietreader.library.shelf import ShelfManager

    state, _ = legacy(tmp_path)
    shelf = ShelfManager(tmp_path)
    shelf.create_category("新分类")
    record = state["books"][0]
    source = Path(record["path"])
    original = source.read_bytes()
    plan = ShelfChange(shelf, [record])
    target = plan.move(source, "新分类")
    plan.apply()
    if committed:
        record["path"] = str(target)
        write(tmp_path / "state.json", dict(state, shelf_generation=plan.token))
    store = StateStore(tmp_path)
    assert store.migrated and not store.read_only and not plan.journal.exists()
    assert target.exists() == committed and source.exists() != committed
    assert Path(store.state["books"][0]["path"]).read_bytes() == original
    assert store.state["bookmarks"] == state["bookmarks"]


@pytest.mark.parametrize("initial", [True, False])
def test_process_crash_before_commit_is_recoverable(tmp_path, initial):
    legacy(tmp_path)
    before = originals(tmp_path)
    if not initial:
        expected = StateStore(tmp_path).state
    code = """
import os, sys
from pathlib import Path
from quietreader.persistence import database
from quietreader.persistence.store import StateStore
write = database._write
def crash(conn, *args):
    conn.execute("PRAGMA cache_size=3")
    write(conn, *args)
    os._exit(71)
database._write = crash
db = StateStore(Path(sys.argv[1]))
db.state["positions"].clear()
db.state["bookmarks"].clear()
db.state["term_notes"] = {"x": [dict(term=str(n), note="a"*1000) for n in range(200)]}
db.save()
"""
    env = dict(os.environ, PYTHONPATH=str(Path(__file__).resolve().parents[1] / "src"))
    child = subprocess.run([sys.executable, "-c", code, str(tmp_path)], env=env, timeout=25)
    assert child.returncode == 71 and originals(tmp_path) == before
    assert (tmp_path / database.FILENAME).exists() != initial
    recovered = StateStore(tmp_path)
    assert recovered.migrated == initial and not recovered.read_only
    assert recovered.state["bookmarks"] and recovered.state["positions"]
    if not initial:
        assert recovered.state == expected
    assert originals(tmp_path) == before


def test_existing_sqlite_wins_over_stale_json(tmp_path):
    state, _ = legacy(tmp_path)
    db = StateStore(tmp_path)
    db.state["last_book"] = "other"
    assert db.save()
    write(tmp_path / "state.json", dict(state, version=998))
    second = StateStore(tmp_path)
    assert not second.read_only and second.state["last_book"] == "other"
    assert not second.migrated


def test_database_loss_never_triggers_stale_json_reimport(tmp_path):
    legacy(tmp_path)
    db = StateStore(tmp_path)
    db.state["term_notes"].clear()
    assert db.save()
    assert db.backup.exists()
    db.path.rename(tmp_path / "offline.db")
    protected = StateStore(tmp_path)
    assert protected.read_only and protected.warning
    assert not db.path.exists()
    assert not protected.state["term_notes"]


def test_empty_directory_gets_sqlite_only(tmp_path):
    db = StateStore(tmp_path / "书库 100% #")
    assert not db.migrated and not db.read_only
    assert db.save() and db.path.is_file()
    assert not list(db.path.parent.glob("*.json"))
    with closing(sqlite3.connect(db.path)) as sql:
        assert sql.execute("PRAGMA integrity_check").fetchone() == ("ok",)
