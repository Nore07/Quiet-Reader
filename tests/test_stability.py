"""使用合成书籍和临时目录，覆盖 1.0.0 的数据一致性及界面回归。"""
import os
from pathlib import Path
from zipfile import ZipFile

import pytest

os.environ["QT_QPA_PLATFORM"] = "offscreen"
from PySide6.QtCore import QTimer
from PySide6.QtTest import QTest
from PySide6.QtWidgets import QApplication

from quietreader.content import local
from quietreader.domain.models import Settings
from quietreader.library.shelf import book_id_for_path
from quietreader.persistence.data_paths import remap_relocated_shelf_paths
from quietreader.persistence.store import MAX_BOOK_RECORDS, StateStore
from quietreader.ui.reader import PageView
from quietreader.ui.window import MainWindow


@pytest.fixture(scope="session")
def app():
    qt = QApplication.instance() or QApplication([])
    qt.setQuitOnLastWindowClosed(False)
    return qt


@pytest.fixture
def library(tmp_path, app):
    store = StateStore(tmp_path / "data")
    windows = []

    def open_window():
        window = MainWindow(store, enable_system=False)
        windows.append(window)
        return window

    yield store, open_window
    for window in windows:
        window.shutdown()
        window.deleteLater()
    app.processEvents()


def make_book(path):
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text("第一章 开始\n测试样本内容。" * 10, encoding="utf-8")
    return {"id": book_id_for_path(path), "title": path.stem, "path": str(path)}


def seed(store, folder="uncategorized"):
    row = make_book(store.path.parent / "bookshelf" / folder / "sample.txt")
    key = row["id"]
    store.state.update(books=[row], last_book=key,
                       term_notes={key: [{"term": "样本", "note": "甲书专属"}]},
                       bookmarks={key: [{"section_id": "txt:0:0", "label": "原书", "offset": 0}]})
    store.save()
    return row


def reopen(store):
    directory = store.path.parent
    restored = StateStore(directory)
    if not restored.read_only:
        remap_relocated_shelf_paths(restored.state, directory)
    return restored


def test_rename_failed_second_write_keeps_book_and_notes_joined(library, monkeypatch):
    store, open_window = library
    seed(store, "Library")
    window = open_window()
    write = store._atomic_write_json

    def fail_notes(path, *args):
        if path == store.term_notes_path:
            raise OSError("模拟词条文件写入失败")
        write(path, *args)

    with monkeypatch.context() as guard:
        guard.setattr(store, "_atomic_write_json", fail_notes)
        ok = window.rename_shelf_category("Library", "Travel")
        disk = reopen(store).state
        saved = disk["books"][0]
        assert Path(saved["path"]).is_file(), "重启时书架记录指向不存在的文件"
        assert disk["term_notes"].get(saved["id"]), "词条未同步"
        assert Path(saved["path"]).parent.name == ("Travel" if ok else "Library")


def test_move_survives_unwritable_storage(library, monkeypatch):
    store, open_window = library
    row = seed(store)
    window = open_window()
    window.shelf_manager.create_category("Travel")

    def unavailable():
        raise OSError("模拟磁盘写入失败")

    with monkeypatch.context() as guard:
        guard.setattr(store, "save", unavailable)
        window.move_shelf_books([row["id"]], "Travel")
        disk = reopen(store).state
        assert Path(disk["books"][0]["path"]).is_file(), "保存失败后，原书架记录找不到文件"


def test_same_filename_different_book_does_not_inherit_notes(library, tmp_path):
    store, open_window = library
    row = seed(store)
    original = Path(row["path"])
    original.rename(original.with_name("changed.txt"))
    other = tmp_path / "sample.txt"
    other.write_text("第二本书，内容完全不同。", encoding="utf-8")
    window = open_window()
    added = window.add_book_paths([other])
    if not added:
        assert store.state["term_notes"].get(row["id"])
        return
    book = local.load_book(added[0]["path"])
    window._loaded(book)
    assert not window.get_term_notes() and not window.bookmarks.count(), "新书显示了旧书的词条或书签"
    assert any(store.state["term_notes"].values()), "旧书的词条应保留待重新关联"


def test_catalog_capacity_preserves_old_rows(library, tmp_path):
    store, open_window = library
    base = store.path.parent / "bookshelf" / "uncategorized"
    rows = [make_book(base / f"{n:03d}.txt") for n in range(MAX_BOOK_RECORDS)]
    before = {row["id"] for row in rows}
    store.state["books"] = rows
    store.save()
    window = open_window()
    extra = tmp_path / "extra.txt"
    make_book(extra)
    added = window.add_book_paths([extra])
    saved = StateStore(store.path.parent).state
    after = {row["id"] for row in saved["books"]}
    assert before <= after, "添加新书挤掉了旧书"
    assert {row["id"] for row in added} <= after


def test_large_valid_state_never_overwrites_last_readable_copy(tmp_path):
    store = StateStore(tmp_path)
    seed(store)
    ids = [f"{i:024x}" for i in range(500)]
    sid = "epub:OEBPS/Text/chapter-001.xhtml:0"
    store.state["books"] = [
        dict(id=k, path="D:/Reader/data/bookshelf/uncategorized/" + k + ".epub",
             source_path="D:/Library/" + k + ".epub", title="书"*300, author="人"*300,
             encoding="EPUB", last_read="2026-01-01T12:00:00+00:00", title_override="名"*200)
        for k in ids
    ]
    store.state["last_book"] = ids[0]
    store.state["term_notes"] = {}
    store.state["positions"] = {k: dict(section_id=sid, offset=500) for k in ids}
    store.state["jump_history"] = {
        k: [dict(section_id=sid, offset=i*500) for i in range(30)] for k in ids[:100]
    }
    store.state["bookmarks"] = {
        k: [dict(section_id=sid, offset=500, label="段落 · 第 1 页", note="记"*1000,
                 created="2026-01-01T12:00:00+00:00")] for k in ids[:200]
    }
    saved = [store.save(), store.save()]
    restored = StateStore(tmp_path)
    assert not restored.read_only and restored.state["books"], "主文件和备份均无法加载"
    if False not in saved:
        assert len(restored.state["books"]) == 500
        assert len(restored.state["bookmarks"]) == 200


def test_relocation_moves_both_histories(tmp_path):
    directory = tmp_path / "new"
    source = tmp_path / "old" / "bookshelf" / "uncategorized" / "a.txt"
    dest = directory / "bookshelf" / "uncategorized" / "a.txt"
    row = make_book(source)
    make_book(dest)
    store = StateStore(directory)
    k = row["id"]
    pos = dict(section_id="txt:0:0", offset=10)
    store.state.update(books=[row], last_book=k, positions={k: pos}, jump_history={k: [pos]},
                       forward_history={k: [pos]}, term_notes={k: [dict(term="a", note="example")]})
    store.save()
    migrated = reopen(store)
    migrated.save()
    restored = StateStore(directory).state
    new_key = restored["books"][0]["id"]
    assert Path(restored["books"][0]["path"]) == dest
    assert new_key in restored["positions"] and new_key in restored["term_notes"]
    assert new_key in restored["jump_history"] and new_key in restored["forward_history"]


def test_relocation_keeps_legacy_identity_while_notes_are_busy(tmp_path, monkeypatch):
    directory = tmp_path / "new"
    row = make_book(tmp_path / "old" / "bookshelf" / "uncategorized" / "one.txt")
    copied = directory / "bookshelf" / "uncategorized" / "one.txt"
    make_book(copied)
    original_id = row["id"]
    store = StateStore(directory)
    store.state.update(books=[row], last_book=original_id,
                       term_notes={original_id: [dict(term="别名", note="迁移前记录")]})
    assert store.save()
    read_text = Path.read_text

    def busy(path, *args, **kwargs):
        if path == store.term_notes_path:
            raise PermissionError("file busy")
        return read_text(path, *args, **kwargs)

    with monkeypatch.context() as guard:
        guard.setattr(Path, "read_text", busy)
        relocating = reopen(store)
        assert relocating.term_notes_read_only and relocating.save()
    restored = reopen(store)
    record = restored.state["books"][0]
    assert Path(record["path"]) == copied
    assert record["id"] == original_id == restored.state["last_book"]
    assert restored.state["term_notes"][record["id"]][0]["note"] == "迁移前记录"
    assert not remap_relocated_shelf_paths(restored.state, directory)


def test_epub_long_section_bookmark_roundtrip(library, tmp_path):
    store, open_window = library
    path = tmp_path / "sample.epub"
    name = "OEBPS/Text/" + "Chapter_01_" * 17 + ".xhtml"
    with ZipFile(path, "w") as archive:
        archive.writestr("mimetype", "application/epub+zip")
        archive.writestr("META-INF/container.xml",
                         '<container><rootfiles><rootfile full-path="book.opf"/></rootfiles></container>')
        archive.writestr("book.opf", f'<package><manifest><item id="one" href="{name}" '
                         'media-type="application/xhtml+xml"/></manifest>'
                         '<spine><itemref idref="one"/></spine></package>')
        archive.writestr(name, "<html><body><p>第一章 样书。</p></body></html>")
    book = local.load_book(path)
    window = open_window()
    window._loaded(book)
    window.add_bookmark()
    assert window.save_state()
    assert len(store.state["bookmarks"][book.id]) == 1
    assert len(StateStore(store.path.parent).state["bookmarks"].get(book.id, [])) == 1


def test_empty_notes_after_backup_recovery_stay_empty(tmp_path):
    store = StateStore(tmp_path)
    seed(store)
    store.save()
    store.term_notes_path.write_text("{", encoding="utf-8")
    recovered = StateStore(tmp_path)
    assert recovered.state["term_notes"]
    recovered.state["term_notes"].clear()
    recovered.save()
    assert not StateStore(tmp_path).state["term_notes"], "保存空集合后旧备份再次生效"


def test_reflow_roundtrip_keeps_original_text_visible(app):
    view = PageView()
    try:
        view.resize(460, 480)
        view.show()
        view.set_text("山间🌲来信\n" * 500)
        app.processEvents()
        view.go_page(2)
        anchor = view.offset
        view.apply_settings(Settings(font_size=32, line_height=2.1))
        assert view.page_offsets[view.page] <= anchor < view.page_offsets[view.page + 1]
        QTest.qWait(5500)
        view.apply_settings(Settings())
        assert view.page_offsets[view.page] <= anchor < view.page_offsets[view.page + 1]
    finally:
        view.close()


def test_embedded_shortcut_capture_pauses_and_restores_bindings(library, app):
    class FakeKeys:
        enabled = None

        def configure(self, enabled, key):
            self.enabled = enabled
            return ""

        def unregister(self):
            self.enabled = False

        def close(self):
            pass

    _, open_window = library
    window = open_window()
    window.hotkey, window.emergency_hotkey = FakeKeys(), FakeKeys()
    window.apply_settings(Settings(global_hotkey=True, language="en"))
    window.show()
    window.show_settings("shortcuts")
    app.processEvents()
    recorded = []

    def observe():
        dialog = app.activeModalWidget()
        recorded.extend([window.hotkey.enabled, window.emergency_hotkey.enabled])
        if dialog:
            dialog.reject()

    QTimer.singleShot(60, observe)
    window.settings_page.binding_buttons["emergency_key"].click()
    assert recorded == [False, False]
    assert window.hotkey.enabled and window.emergency_hotkey.enabled
    assert window.config_button.accessibleName() == "Configuration"


def test_focus_zero_opacity_keeps_minimal_hit_area(library, app):
    from PySide6.QtCore import QPoint
    from quietreader.domain.models import Book, Section

    _, open_window = library
    window = open_window()
    window.show()
    window._loaded(Book("test", "test.txt", "test", sections=[Section("one", "one", "Text " * 40)]))
    window.apply_settings(Settings(opacity=0))
    window.toggle_focus()
    app.processEvents()
    point = window.reader.mapTo(window, QPoint(1, 1))
    assert window.grab().toImage().pixelColor(point).alpha() == 1
    window.toggle_focus()
    app.processEvents()
    point = window.reader.mapTo(window, QPoint(1, 1))
    assert window.grab().toImage().pixelColor(point).alpha() == 255
