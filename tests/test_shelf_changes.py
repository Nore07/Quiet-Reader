from pathlib import Path
import os

os.environ.setdefault("QT_QPA_PLATFORM", "offscreen")

import pytest
from PySide6.QtTest import QTest
from PySide6.QtWidgets import QApplication
from quietreader.content import local
from quietreader.persistence.store import StateStore
from quietreader.ui.window import MainWindow


@pytest.fixture(scope="module")
def qt():
    return QApplication.instance() or QApplication([])


@pytest.fixture
def window(qt, tmp_path):
    view = MainWindow(StateStore(tmp_path / "data"), enable_system=False)
    yield view
    view.shutdown()


def sample(path):
    path.write_text("第一章 开篇\n一封信从远方寄来。", encoding="utf-8")
    return path


def test_replaced_source_gets_separate_record(window, tmp_path):
    path = sample(tmp_path / "story.txt")
    old = window.add_book_paths([path])[0]
    window._loaded(local.load_book(old["path"]))
    window.add_bookmark()
    path.write_text("这是完全不同的另一本书。", encoding="utf-8")
    new = window.add_book_paths([path])[0]
    assert old["id"] != new["id"] and old["path"] != new["path"]
    window._loaded(local.load_book(new["path"]))
    assert not window.bookmarks.count()
    assert window.store.state["bookmarks"][old["id"]]
    assert window.add_book_paths([path])[0]["id"] == new["id"]


def test_size_checked_before_copy(window, tmp_path, monkeypatch):
    sample(tmp_path / "large.txt")
    (tmp_path / "empty.txt").touch()
    monkeypatch.setattr(local, "MAX_FILE", 8)
    assert not window.add_book_paths([tmp_path / "empty.txt", tmp_path / "large.txt"])
    assert not list(window.shelf_manager.root.rglob("*.txt"))


def test_async_import_survives_bad_item(window, tmp_path):
    paths = [sample(tmp_path / f"{i}.txt") for i in range(3)]
    window.start_shelf_import([paths[0], tmp_path / "missing.txt", *paths[1:]])
    for _ in range(500):
        if not window.loading:
            break
        QTest.qWait(10)
    assert not window.loading
    assert len(StateStore(window.store.path.parent).state["books"]) == 3


def test_move_and_restart_keep_identity(window, tmp_path):
    row = window.add_book_paths([sample(tmp_path / "story.txt")])[0]
    key = row["id"]
    window._loaded(local.load_book(row["path"]))
    window.add_bookmark()
    window.create_shelf_category("A")
    window.move_shelf_books([key], "A")
    assert window.book.id == key and Path(window.book.path).parent.name == "A"
    assert window.rename_shelf_category("A", "B")
    assert window.book.id == key
    restored = StateStore(window.store.path.parent).state
    assert restored["books"][0]["id"] == key and restored["bookmarks"][key]


@pytest.mark.parametrize("action", ["move", "delete", "remove", "keep", "rename"])
def test_save_failure_after_change_rolls_back(window, tmp_path, action, monkeypatch):
    row = window.add_book_paths([sample(tmp_path / "story.txt")])[0]
    key = row["id"]
    window.create_shelf_category("A")
    window.create_shelf_category("B")
    window.move_shelf_books([key], "A")
    row = window.store.state["books"][0]
    key, path = row["id"], Path(row["path"])
    window._loaded(local.load_book(path))
    initial = window.store.state["books"][0].copy()
    save = window.store.save

    def fail_after_change():
        if not path.exists() or initial not in window.store.state["books"]:
            raise OSError("simulated write error")
        return save()

    monkeypatch.setattr(window.store, "save", fail_after_change)
    if action == "move":
        window.move_shelf_books([key], "B")
    elif action == "remove":
        window.remove_shelf_book(key)
    elif action == "rename":
        window.rename_shelf_category("A", "C")
    else:
        window.delete_shelf_category("A", delete_books=action == "delete")
    assert path.is_file()
    assert window.book.id == key and Path(window.book.path) == path
    assert StateStore(window.store.path.parent).state["books"][0] == initial
    assert window.store.state["books"][0] == initial


@pytest.mark.parametrize("committed", [True, False])
def test_interrupted_move_restores_correct_generation(tmp_path, committed):
    from quietreader.library.change import ShelfChange
    from quietreader.library.shelf import ShelfManager

    store = StateStore(tmp_path / "data")
    manager = ShelfManager(store.path.parent)
    path = manager.add_book(sample(tmp_path / "sample.txt"))
    manager.create_category("Folder")
    record = {"id": "sample", "path": str(path), "title": "sample"}
    store.state["books"] = [record]
    store.save()
    plan = ShelfChange(manager, [record])
    target = plan.move(path, "Folder")
    plan.apply()
    if committed:
        record["path"] = str(target)
        store.state["shelf_generation"] = plan.token
        store.save()
    restored = StateStore(store.path.parent)
    assert not restored.read_only and not plan.journal.exists()
    assert Path(restored.state["books"][0]["path"]).is_file()
    assert target.exists() == committed and path.exists() != committed


def test_failed_add_leaves_original_and_no_copies(window, tmp_path, monkeypatch):
    path = sample(tmp_path / "source.txt")
    monkeypatch.setattr(window.store, "save", lambda: False)
    assert not window.add_book_paths([path])
    assert path.exists() and not window.store.state["books"]
    assert not list(window.shelf_manager.root.rglob("*.txt"))


def test_cancel_import_does_not_publish_partial_records(window, tmp_path):
    sources = [sample(tmp_path / f"cancel-{i}.txt") for i in range(12)]
    window.start_shelf_import(sources)
    window.batch_task.cancel.set()
    for _ in range(500):
        if not window.loading:
            break
        QTest.qWait(10)
    assert not window.loading and not window.store.state["books"]
    assert all(p.exists() for p in sources)
    assert not list(window.shelf_manager.root.rglob("*.txt"))


def test_new_content_at_old_path_survives_remove(window, tmp_path):
    row = window.add_book_paths([sample(tmp_path / "story.txt")])[0]
    copy = Path(row["path"])
    copy.write_text("另一份文档", encoding="utf-8")
    assert not window.remove_shelf_book(row["id"])
    assert copy.read_text(encoding="utf-8") == "另一份文档"
    assert window.store.state["books"][0]["id"] == row["id"]


def test_no_copy_starts_if_shelf_volume_is_full(window, tmp_path, monkeypatch):
    import shutil
    from types import SimpleNamespace

    original = sample(tmp_path / "source.txt")
    existing = window.add_book_paths([original])[0]
    monkeypatch.setattr(shutil, "disk_usage", lambda _: SimpleNamespace(free=0))
    monkeypatch.setattr(shutil, "copy2", lambda *_: pytest.fail("copy started on a full disk"))
    assert window.add_book_paths([original])[0]["id"] == existing["id"]
    assert not window.add_book_paths([sample(tmp_path / "another.txt")])
    assert window.store.state["books"] == [existing]


def test_cancel_preserves_modified_import_copy(window, tmp_path):
    from threading import Event
    from quietreader.library.imports import prepare_books

    shelf = window.shelf_manager
    batch = prepare_books(shelf, [], [sample(tmp_path / "book.txt")], Event(), lambda _: None)
    target = Path(batch.created[0]["path"])
    target.write_text("用户已修改副本", encoding="utf-8")
    batch.discard(shelf)
    assert target.read_text(encoding="utf-8") == "用户已修改副本"
