"""Persistence failures must not let the app publish stale or torn records."""
from contextlib import closing
import json
import sqlite3

import pytest

from quietreader.persistence import database
from quietreader.persistence.store import StateStore


def test_failed_commit_preserves_live_and_backup(tmp_path, monkeypatch):
    store = StateStore(tmp_path)
    live, backup = store.path.read_bytes(), store.backup.read_bytes()

    def full(*args):
        raise sqlite3.OperationalError("disk full")

    monkeypatch.setattr(database, "_write_records", full)
    store.state["last_browse_dir"] = "长" * 256
    assert not store.save() and store.save_error
    assert store.path.read_bytes() == live
    assert store.backup.read_bytes() == backup


def test_progress_writes_do_not_replace_unchanged_notes(tmp_path):
    store = StateStore(tmp_path)
    store.state["term_notes"] = {"a": [{"term": "甲", "note": "首条"}]}
    assert store.save()
    with closing(sqlite3.connect(store.path)) as sql:
        sql.execute("""CREATE TRIGGER guard BEFORE DELETE ON term_notes
                       BEGIN SELECT RAISE(ABORT,'unchanged note'); END""")
    store.state["positions"]["a"] = {"section_id": "one", "offset": 36}
    assert store.save()
    with closing(sqlite3.connect(store.path)) as sql:
        sql.execute("DROP TRIGGER guard")
    store.state["term_notes"]["a"][0]["note"] = "修改"
    assert store.save()
    assert StateStore(tmp_path).state["term_notes"]["a"][0]["note"] == "修改"


@pytest.mark.parametrize("failure", [OSError, KeyboardInterrupt])
def test_interrupted_transaction_restores_previous_generation(tmp_path, monkeypatch, failure):
    store = StateStore(tmp_path)
    store.state["term_notes"] = {"a": [{"term": "甲", "note": "首条"}]}
    assert store.save()
    original = database._write

    def interrupted(*args):
        original(*args)
        raise failure()

    monkeypatch.setattr(database, "_write", interrupted)
    store.state["term_notes"]["a"][0]["note"] = "修改"
    store.state["last_book"] = "a"
    if failure is KeyboardInterrupt:
        with pytest.raises(KeyboardInterrupt):
            store.save()
    else:
        assert not store.save()
    reopened = StateStore(tmp_path)
    assert not reopened.read_only
    assert not reopened.state["last_book"]
    assert reopened.state["term_notes"]["a"][0]["note"] == "首条"


def test_legacy_inline_notes_survive_read_only_sidecar(tmp_path):
    path = tmp_path / "state.json"
    path.write_text(json.dumps({"term_notes": {"a": [{"term": "A", "note": "note"}]}}))
    (tmp_path / "term_notes.json").write_text('{"version":999}')
    loaded = StateStore(tmp_path)
    assert loaded.term_notes_read_only and not loaded.save()
    assert not loaded.path.exists()
    assert StateStore(tmp_path).state["term_notes"]["a"][0]["term"] == "A"


def test_busy_database_does_not_use_stale_json_or_backup(tmp_path):
    store = StateStore(tmp_path)
    store.state["last_book"] = "latest"
    assert store.save()
    with closing(sqlite3.connect(store.path)) as sql:
        sql.execute("BEGIN EXCLUSIVE")
        denied = StateStore(tmp_path)
        assert denied.read_only and not denied.save()
        assert denied.state["last_book"] == ""
    assert StateStore(tmp_path).state["last_book"] == "latest"


def test_transient_lock_can_retry_without_losing_a_write(tmp_path):
    store = StateStore(tmp_path)
    store.state["last_book"] = "latest"
    with closing(sqlite3.connect(store.path)) as sql:
        sql.execute("BEGIN IMMEDIATE")
        assert not store.save()
    assert store.save() and not store.save_error
    assert StateStore(tmp_path).state["last_book"] == "latest"


def test_stale_reader_cannot_overwrite_newer_progress(tmp_path):
    first = StateStore(tmp_path)
    second = StateStore(tmp_path)
    first.state["last_book"] = "first"
    second.state["last_book"] = "second"
    assert first.save()
    assert not second.save() and second.read_only
    assert StateStore(tmp_path).state["last_book"] == "first"


def test_corrupt_database_shows_only_a_read_only_backup(tmp_path):
    db = StateStore(tmp_path)
    db.state["term_notes"] = {"a": [{"term": "甲", "note": "备份"}]}
    assert db.save()
    db.path.write_bytes(b"broken file")
    db2 = StateStore(tmp_path)
    assert db2.read_only and db2.warning and db2.state["term_notes"]["a"][0]["note"] == "备份"
    assert not db2.save()
    assert db.path.read_bytes() == b"broken file"


def test_backup_failure_does_not_report_commit_failure(tmp_path, monkeypatch):
    db = StateStore(tmp_path)
    old = db.backup.read_bytes()

    def fail(*args):
        raise OSError("permission denied")

    monkeypatch.setattr(database, "backup", fail)
    db.state["term_notes"] = {"a": [{"term": "甲", "note": "说明"}]}
    assert db.save() and db.warning
    assert db.backup.read_bytes() == old
    assert StateStore(tmp_path).state["term_notes"]["a"][0]["note"] == "说明"
