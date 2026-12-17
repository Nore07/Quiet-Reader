"""Exercise the reader's layouts in a disposable library without desktop integration."""
import os

os.environ.setdefault("QT_QPA_PLATFORM", "offscreen")

import pytest
from PySide6.QtGui import QFontMetrics
from PySide6.QtTest import QTest
from PySide6.QtWidgets import QApplication

from quietreader.content.local import load_book
from quietreader.domain.models import Settings
from quietreader.persistence.store import StateStore
from quietreader.ui.window import MainWindow


@pytest.fixture(scope="module")
def app():
    qt = QApplication.instance() or QApplication([])
    qt.setQuitOnLastWindowClosed(False)
    return qt


@pytest.fixture
def window(app, tmp_path):
    store = StateStore(tmp_path / "library")
    store.state["settings"]["language"] = "zh_CN"
    win = MainWindow(store, enable_system=False)
    win.resize(900, 660)
    win.show()
    app.processEvents()
    yield win
    win.shutdown()
    win.deleteLater()
    app.processEvents()


def open_sample(window, tmp_path):
    path = tmp_path / "海风经过旧车站.txt"
    path.write_text(
        "第一章 起点\n" + "列车经过海边的车站。\n" * 60
        + "第二章 " + "很长的章节标题" * 5 + "\n"
        + "天快黑了，长椅上还留着一本书。\n" * 80,
        encoding="utf-8",
    )
    record = window.add_book_paths([path])[0]
    window._loaded(load_book(record["path"]))
    QTest.qWait(210)


def fits(label):
    return label.contentsRect().width() >= QFontMetrics(label.font()).horizontalAdvance(label.text())


def test_empty_reader_shows_existing_actions_only(window, tmp_path, monkeypatch):
    assert not window.sidebar.isVisible()
    assert not window.reader_navigation.isVisible()
    assert not window.progress.isVisible()
    assert not window.status.isVisible()
    assert window.welcome_button.isVisible()
    calls = []
    monkeypatch.setattr(window, "choose_file", lambda: calls.append("open"))
    window.welcome_button.click()
    assert calls == ["open"]
    open_sample(window, tmp_path)
    assert not window.welcome_button.isVisible()
    assert window.sidebar.isVisible() and window.progress.isVisible()
    window._clear_current_book()
    assert window.welcome_button.isVisible()
    assert not window.sidebar.isVisible()
    window.welcome_button.click()
    assert window.main_pages.currentWidget() is window.shelf


def test_reader_progress_and_chapter_context(window, tmp_path, app):
    open_sample(window, tmp_path)
    assert "%" not in window.sidebar_book_meta.text()
    assert not window.status.isVisible()
    assert window.header_crumb.text() == window.chapter_title.text()
    assert "%" in window.footer_book_progress.text()
    assert "%" in window.progress.toolTip() and "%" not in window.page_label.text()
    assert not window.chapters.horizontalScrollBar().isVisible()
    assert window.chapters.item(1).toolTip() == window.chapters.item(1).text()
    window.toggle_sidebar()
    app.processEvents()
    assert window.book.title in window.header_crumb.text()
    window.show_shelf_page()
    assert not window.status.isVisible()
    window.show_settings("reading")
    assert not window.status.isVisible()


def test_narrow_manual_sidebar_keeps_labels_and_history_controls(window, tmp_path):
    open_sample(window, tmp_path)
    window._navigate_with_jump_history(1, 0)
    window._navigate_with_jump_history(0, 150)
    window.jump_back()
    window.resize(380, 460)
    window.toggle_sidebar()
    QTest.qWait(240)
    assert window.sidebar.isVisible()
    for label in (window.page_label, window.footer_book_progress):
        assert label.isVisible() and fits(label)
    for button in (window.jump_back_button, window.jump_forward_button, window.previous, window.next):
        assert button.isVisible() and button.width() >= 20
    window.toggle_sidebar()
    QTest.qWait(230)
    assert fits(window.page_label) and fits(window.footer_book_progress)
    assert abs(window.page_label.geometry().center().y()
               - window.footer_book_progress.geometry().center().y()) <= 1


def test_warning_survives_routine_messages_and_retranslation(window, tmp_path, monkeypatch):
    open_sample(window, tmp_path)
    with monkeypatch.context() as patch:
        patch.setattr(window.store, "save", lambda: False)
        assert not window.save_state()
        window.set_status("书签已添加。")
        window.show_settings("reading")
        assert window.status.isVisible() and "保存失败" in window.status.text()
        window.apply_settings(Settings(language="en"))
        assert "Could not save" in window.status.text()
    assert window.save_state()
    assert not window.status.isVisible()
    window.store.warning = "Recovered from backup"
    window.set_status("书签已添加。")
    assert window.status.isVisible() and window.status.text() == window.store.warning


def test_wide_page_centers_text_without_changing_reading_position(window, tmp_path):
    open_sample(window, tmp_path)
    window.open_section(1, 78)
    window.resize(1440, 780)
    QTest.qWait(240)
    view = window.reader
    assert view.width() - 2 * window.settings.padding == 38 * window.settings.font_size
    assert abs(view.mapTo(window.reader_page, view.rect().center()).x()
               - window.reader_page.rect().center().x()) <= 1
    assert window.progress.width() == view.width() == window.reader_navigation.width()
    assert view.offset == 78
    window.toggle_focus()
    QTest.qWait(220)
    assert view.width() == window.width()
    assert not window.grip.isVisible()
    window.toggle_focus()
    QTest.qWait(220)
    assert view.offset == 78
    assert window.grip.isVisible()
    assert view.width() < window.width() - window.sidebar.width()
