import json

import pytest

from quietreader.persistence import store as storage
from quietreader.persistence.store import StateStore


def test_reject_oversize_before_rotating_backups(tmp_path, monkeypatch):
    store = StateStore(tmp_path)
    store.save()
    original = store.path.read_bytes()
    monkeypatch.setattr(storage, "MAX_STATE_BYTES", len(original) + 32, raising=False)
    store.state["last_browse_dir"] = "长" * 256
    assert store.save() is False
    assert store.path.read_bytes() == original
    assert not store.backup.exists()


def test_progress_writes_do_not_replace_unchanged_notes(tmp_path):
    store = StateStore(tmp_path)
    store.state["term_notes"] = {"a": [{"term": "甲", "note": "首条"}]}
    store.save()
    first = store.term_notes_path.stat().st_ino
    store.state["positions"]["a"] = {"section_id": "one", "offset": 36}
    store.save()
    assert store.term_notes_path.stat().st_ino == first
    store.state["term_notes"]["a"][0]["note"] = "修改"
    store.save()
    assert StateStore(tmp_path).state["term_notes"]["a"][0]["note"] == "修改"


@pytest.mark.parametrize("failure", [OSError, KeyboardInterrupt])
def test_interrupted_pair_restores_previous_generation(tmp_path, monkeypatch, failure):
    store = StateStore(tmp_path)
    store.state["term_notes"] = {"a": [{"term": "甲", "note": "首条"}]}
    store.save()
    original = store._atomic_write_json

    def interrupted(path, *args):
        if path == store.path:
            raise failure()
        original(path, *args)

    monkeypatch.setattr(store, "_atomic_write_json", interrupted)
    store.state["term_notes"]["a"][0]["note"] = "修改"
    store.state["last_book"] = "a"
    with pytest.raises(failure):
        store.save()
    reopened = StateStore(tmp_path)
    assert not reopened.read_only
    assert not reopened.state["last_book"]
    assert reopened.state["term_notes"]["a"][0]["note"] == "首条"


def test_legacy_inline_notes_survive_read_only_sidecar(tmp_path):
    store = StateStore(tmp_path)
    store.path.write_text(json.dumps({"term_notes": {"a": [{"term": "A", "note": "note"}]}}))
    store.term_notes_path.write_text('{"version":999}')
    loaded = StateStore(tmp_path)
    assert loaded.term_notes_read_only
    loaded.save()
    assert StateStore(tmp_path).state["term_notes"]["a"][0]["term"] == "A"


def test_busy_main_file_does_not_rotate_an_older_backup(tmp_path, monkeypatch):
    store = StateStore(tmp_path)
    store.save()
    store.state["last_book"] = "latest"
    store.save()
    read = type(store.path).read_text

    def denied(path, *args, **kwargs):
        if path == store.path:
            raise PermissionError("busy")
        return read(path, *args, **kwargs)

    with monkeypatch.context() as guard:
        guard.setattr(type(store.path), "read_text", denied)
        assert StateStore(tmp_path).read_only
    assert StateStore(tmp_path).state["last_book"] == "latest"
    assert not store.path.with_suffix(".damaged.json").exists()


def test_transient_permission_failure_retries_replace(tmp_path, monkeypatch):
    store = StateStore(tmp_path)
    store.save()
    replace = storage.os.replace
    failures = []

    def fail_once(src, dst):
        if dst == store.path and not failures:
            failures.append(dst)
            raise PermissionError("brief sharing conflict")
        return replace(src, dst)

    monkeypatch.setattr(storage.os, "replace", fail_once)
    store.state["last_book"] = "latest"
    assert store.save()
    assert failures and StateStore(tmp_path).state["last_book"] == "latest"
