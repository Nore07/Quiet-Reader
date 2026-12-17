"""Exercise the reader's layouts in a disposable library without desktop integration."""
import os

os.environ.setdefault("QT_QPA_PLATFORM", "offscreen")

import pytest
from PySide6.QtCore import QBuffer, QEvent, QIODevice, QPoint, QPointF, Qt
from PySide6.QtGui import QFont, QFontMetrics, QImage, QKeyEvent, QWheelEvent
from PySide6.QtTest import QTest
from PySide6.QtWidgets import QApplication, QLabel

from quietreader.content.local import load_book
from quietreader.domain.models import Section, Settings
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


def wait_for_reflow(reader):
    for _ in range(120):
        QTest.qWait(20)
        if not reader._resize_reflow_timer.isActive():
            # A queued callback scrolls the selected search hit into view after reflow.
            QApplication.processEvents()
            if not reader._resize_reflow_timer.isActive():
                return
    pytest.fail("Reader layout did not settle")


def illustrated_book(window, tmp_path, *texts):
    image = QImage(260, 400, QImage.Format.Format_RGB32)
    image.fill(0x527D95)
    buffer = QBuffer()
    assert buffer.open(QIODevice.OpenModeFlag.WriteOnly) and image.save(buffer, "PNG")
    payload = bytes(buffer.data())
    path = tmp_path / "潮汐.txt"
    path.write_text("第一章 渡口\n清晨的海边。", encoding="utf-8")
    book = load_book(window.add_book_paths([path])[0]["path"])
    book.sections = [
        Section(f"part{i}", f"第{i+1}章", text, images={
            pos: payload for pos, ch in enumerate(text) if ch == "\ufffc"
        })
        for i, text in enumerate(texts)
    ]
    window._loaded(book)
    window.toggle_focus()
    QTest.qWait(220)
    return window.reader


def test_focus_warns_before_the_exact_image_page_and_survives_reflow(window, tmp_path):
    prefix = "🌊海风吹过长堤，站台上挤满了人。\n" * 28
    reader = illustrated_book(window, tmp_path, prefix + "\ufffc\n" + "沿河散步。\n" * 24)
    for width, height in [(900, 660), (420, 460)]:
        window.resize(width, height)
        wait_for_reflow(reader)
        page = reader.page_for_section_offset(window.book.sections[0], len(prefix)) - 1
        assert 1 < page < reader.page_count - 1
        reader.go_page(page - 2)
        assert not reader.image_hint.isVisible()
        window.turn_page(1)
        assert reader.image_hint.isVisible() and reader.image_hint.text() == "下页有插画"
        assert reader.image_hint.testAttribute(Qt.WidgetAttribute.WA_TransparentForMouseEvents)
        assert reader.image_hint.geometry().top() >= reader.settings.padding + reader.page_height
        assert reader.rect().contains(reader.image_hint.geometry())
        assert not window.sidebar.isVisible() and window.focusWidget() is reader
        QTest.keyClick(reader, Qt.Key.Key_PageDown)
        assert reader.page == page and not reader.image_hint.isVisible()
        window.turn_page(-1)
        assert reader.image_hint.isVisible()
    window.toggle_focus()
    QTest.qWait(210)
    assert not reader.image_hint.isVisible()


def test_focus_looks_only_at_next_section_first_page_and_clears_on_switch(window, tmp_path, monkeypatch):
    from quietreader.ui import reader as reader_module

    decoded = []

    class TrackingReader(reader_module.QImageReader):
        def read(self, *args):
            decoded.append(True)
            return super().read(*args)

    with monkeypatch.context() as patch:
        patch.setattr(reader_module, "QImageReader", TrackingReader)
        reader = illustrated_book(window, tmp_path, "渡口。", "🌊开篇\n\ufffc", "下一张。\n" * 60 + "\ufffc", "\ufffc")
        # The tall image follows the heading on a separate page until the width shrinks.
        assert not reader.image_hint.isVisible()
        window.resize(380, 750)
        wait_for_reflow(reader)
        assert not decoded
    assert reader.image_hint.isVisible()
    window.turn_page(1)
    assert window.section_index == 1
    assert reader.page_count == 1
    reader.go_page(reader.page_count - 1)
    assert not reader.image_hint.isVisible()
    window.open_section(2)
    reader.go_page(reader.page_count - 1)
    assert reader.image_hint.isVisible()
    window.turn_page(1)
    assert window.section_index == 3 and not reader.image_hint.isVisible()
    window.open_section(0)
    assert reader.image_hint.isVisible()
    open_sample(window, tmp_path)
    assert not reader.image_hint.isVisible()


def wheel(widget, angle=0, *, pixels=0, phase=Qt.ScrollPhase.NoScrollPhase,
          modifiers=Qt.KeyboardModifier.NoModifier):
    event = QWheelEvent(
        QPointF(30, 40), QPointF(30, 40), QPoint(0, pixels), QPoint(0, angle),
        Qt.MouseButton.NoButton, modifiers, phase, False,
    )
    QApplication.sendEvent(widget, event)


def test_focus_continuous_wheel_and_held_key_pause_before_an_image(window, tmp_path):
    reader = illustrated_book(window, tmp_path, "海边。", "候船室。", "\ufffc", "海上。")
    wheel(reader, -360)
    assert window.section_index == 1 and reader.image_hint.isVisible()
    for _ in range(4):
        QTest.qWait(110)
        wheel(reader, -120)
    assert window.section_index == 1
    QTest.qWait(400)
    wheel(reader, -120)
    assert window.section_index == 2
    window.turn_page(-1)
    repeat = QKeyEvent(QEvent.Type.KeyPress, Qt.Key.Key_PageDown, Qt.KeyboardModifier.NoModifier, "", True)
    QApplication.sendEvent(reader, repeat)
    assert window.section_index == 1
    QTest.keyClick(reader, Qt.Key.Key_PageDown)
    assert window.section_index == 2 and not reader.image_hint.isVisible()
    window.toggle_focus()
    window.open_section(0)
    QTest.qWait(340)
    wheel(reader, -120)
    assert window.section_index == 1 and not reader.image_hint.isVisible()


@pytest.mark.parametrize("mode", ["reading", "focus", "moyu1", "moyu2"])
def test_scroll_bursts_move_only_one_step_in_each_reading_mode(window, tmp_path, monkeypatch, mode):
    open_sample(window, tmp_path)
    if mode == "focus":
        window.toggle_focus()
    if mode.startswith("moyu"):
        monkeypatch.setattr(window, "resample_focus_background", lambda **kwargs: None)
        monkeypatch.setattr(window, "_sync_moyu_visibility", lambda **kwargs: None)
        window.toggle_moyu_mode()
        window._moyu_visibility_timer.stop()
        if mode == "moyu2":
            window.toggle_moyu_lines()
        view = window.moyu_strip
        assert view.line_count == int(mode[-1])
        assert not window.reader.image_hint.isVisible()
    else:
        view = window.reader

    def position():
        return window._moyu_sentence_index if window.moyu_mode else window.reader.page

    QTest.qWait(200)
    assert position() == 0
    wheel(view, -600)
    assert position() == 1 and window.section_index == 0
    for _ in range(6):
        wheel(view, -120)
    assert position() == 1
    QTest.qWait(360)
    assert position() == 1  # No backlog when the mouse stops.
    wheel(view, -120)
    assert position() == 2
    wheel(view, 480)
    wheel(view, 120)
    assert position() == 1


def test_wheel_preserves_small_steps_and_discards_momentum_and_modifiers(window, tmp_path):
    open_sample(window, tmp_path)
    reader = window.reader
    wheel(reader, -60)
    wheel(reader, -120, modifiers=Qt.KeyboardModifier.ControlModifier)
    wheel(reader, -60)
    assert reader.page == 0
    wheel(reader, -60)
    assert reader.page == 1
    wheel(reader, pixels=-600)
    assert reader.page == 1
    QTest.qWait(360)
    wheel(reader, pixels=-250, phase=Qt.ScrollPhase.ScrollMomentum)
    assert reader.page == 1
    wheel(reader, pixels=-35)
    QTest.qWait(220)
    wheel(reader, pixels=-30)
    assert reader.page == 1
    wheel(reader, pixels=-30)
    assert reader.page == 2
    QTest.keyClick(reader, Qt.Key.Key_PageDown)
    assert reader.page == 3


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


def test_manual_sidebar_state_survives_restart_search_and_focus(window, tmp_path, app):
    open_sample(window, tmp_path)
    window.sidebar_toggle.click()
    assert not window.sidebar.isVisible()
    window.open_book_search(initial_query="长椅")
    wait_for_search(window)
    assert window.sidebar.isVisible()
    window.shutdown()

    # Restart while a search had temporarily expanded the manually hidden sidebar.
    restored = MainWindow(StateStore(tmp_path / "library"), enable_system=False)
    try:
        restored.resize(900, 660)
        restored.show()
        restored.restore_last()
        for _ in range(120):
            if restored.book and not restored.loading:
                break
            QTest.qWait(25)
        assert restored.book and not restored.sidebar.isVisible()
        assert restored.sidebar_toggle.accessibleName() == "展开目录栏"
        restored.toggle_focus()
        restored.toggle_focus()
        restored.open_book_search()
        restored.close_book_search()
        assert not restored.sidebar.isVisible()
        restored.sidebar_toggle.click()
        assert restored.sidebar.isVisible()
        restored.resize(400, 520)
        QTest.qWait(220)
        assert not restored.sidebar.isVisible()
        assert restored.save_state()
        assert StateStore(tmp_path / "library").state["settings"]["sidebar_collapsed"] is False
        restored.resize(900, 660)
        assert restored.sidebar.isVisible()
    finally:
        restored.shutdown()
        restored.deleteLater()
        app.processEvents()


def test_sidebar_preference_defaults_and_only_accepts_booleans():
    assert Settings.from_dict({}).sidebar_collapsed is False
    assert Settings.from_dict({"sidebar_collapsed": "false"}).sidebar_collapsed is False
    assert Settings.from_dict({"sidebar_collapsed": True}).sidebar_collapsed is True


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


def wait_for_search(window):
    for _ in range(120):
        if window._book_search_request is None and window._book_search_cancel_event is None:
            return
        QTest.qWait(20)
    pytest.fail("Book search did not finish")


def test_narrow_search_preserves_page_width_and_selected_result(window, tmp_path):
    window.resize(380, 480)
    open_sample(window, tmp_path)
    width = window.reader.width()
    window.open_book_search(initial_query="长椅")
    wait_for_search(window)
    QTest.qWait(220)
    assert window.reader.width() == width
    assert not window.sidebar.isVisible()
    assert window.search_count_label.isVisible() and fits(window.search_count_label)
    assert window.search_preview.isVisible() and "长椅" in window.search_preview.text()
    assert window.search_input.hasFocus() and not window.search_results.isVisible()
    assert fits(window.page_label) and fits(window.footer_book_progress)
    QTest.keyClick(window.search_input, Qt.Key.Key_Return)
    assert window._search_index == 1
    window.search_list_button.click()
    QTest.qWait(30)
    results = window.search_results
    assert results.isVisible() and results.width() == width
    target = window.search_result_model.index(2, 0)
    results.scrollTo(target)
    QTest.mouseClick(results.viewport(), Qt.MouseButton.LeftButton, pos=results.visualRect(target).center())
    assert window._search_index == 2 and not results.isVisible()
    window.search_input.setFocus()
    window.resize(900, 660)
    QTest.qWait(240)
    assert window.sidebar.isVisible() and results.isVisible()
    assert results.currentIndex() == target and window.search_input.hasFocus()
    window.resize(380, 480)
    QTest.qWait(240)
    assert window.search_input.text() == "长椅" and window._search_index == 2
    assert not results.isVisible() and window.reader.width() == width
    QTest.keyClick(window.search_input, Qt.Key.Key_Escape)
    assert not window.search_bar.isVisible() and not window.sidebar.isVisible()


def test_resizing_tracks_the_selected_match_until_the_reader_turns_a_page(window, tmp_path):
    open_sample(window, tmp_path)
    window.open_book_search(initial_query="列车")
    wait_for_search(window)
    window._go_to_search_match(26)
    _, offset, _ = window._search_matches[26]
    view = window.reader
    for width, height in ((380, 460), (900, 660), (560, 500), (380, 460)):
        window.resize(width, height)
        wait_for_reflow(view)
        assert view.offset == offset
        assert view.page_offsets[view.page] <= offset
        assert view.page + 1 == view.page_count or offset < view.page_offsets[view.page + 1]
        results = window.search_results
        if results.isVisible():
            assert window.search_count_label.isVisible() and fits(window.search_count_label)
            assert results.currentIndex().row() == 26
            assert results.viewport().rect().intersects(results.visualRect(results.currentIndex()))
    window.next.click()
    page_offset = view.offset
    assert page_offset > offset
    window.resize(900, 660)
    wait_for_reflow(view)
    assert view.offset == page_offset


def test_inline_search_empty_and_navigation_states(window, tmp_path, app):
    window.resize(420, 440)
    open_sample(window, tmp_path)
    window.open_book_search(initial_query="没有这个词")
    wait_for_search(window)
    assert "无匹配" in window.search_preview.text() and not window.search_next_button.isEnabled()
    assert not window.search_count_label.isVisible()
    assert not window.search_list_button.isEnabled()
    window.search_input.clear()
    assert not window.search_results.isVisible()
    window.search_input.setText("列车")
    wait_for_search(window)
    window.search_list_button.click()
    window.toggle_focus()
    app.processEvents()
    assert not window.search_bar.isVisible() and not window.search_results.isVisible()
    window.toggle_focus()
    app.processEvents()
    assert window.search_bar.isVisible() and not window.search_results.isVisible()
    window.toggle_sidebar()
    assert window.sidebar.isVisible() and not window.search_bar.isVisible()
    window.reading_tabs.setCurrentIndex(window.search_tab_index)
    wait_for_search(window)
    assert not window.sidebar.isVisible() and window.search_input.text() == "列车"
    window.show_settings("appearance")
    assert not window.search_bar.isVisible()
    window.close_settings()
    assert window.search_bar.isVisible()
    window.search_close_button.click()
    assert not window._search_active and not window.search_bar.isVisible()


@pytest.mark.parametrize("opened", [False, True])
def test_ctrl_f_on_shelf_stays_in_scope_and_selects_the_query(window, tmp_path, opened):
    if opened:
        open_sample(window, tmp_path)
    window.show_shelf_page()
    shelf = window.shelf
    shelf._select_scope("recent")
    shelf.search_input.setText("旧车站")
    QTest.qWait(200)
    shelf.book_view.setFocus()
    QTest.keyClick(shelf.book_view, Qt.Key.Key_F, Qt.KeyboardModifier.ControlModifier)
    assert window.main_pages.currentWidget() is shelf
    assert shelf.search_input.hasFocus() and shelf.search_input.selectedText() == "旧车站"
    assert shelf._scope_kind == "recent" and not window._search_active


def test_ctrl_f_does_not_leave_settings_and_still_finds_in_reader(window, tmp_path):
    open_sample(window, tmp_path)
    window.show_settings("reading")
    QTest.keyClick(window.settings_page, Qt.Key.Key_F, Qt.KeyboardModifier.ControlModifier)
    assert window.main_pages.currentWidget() is window.settings_page
    assert not window._search_active
    window.close_settings()
    window.reader.setFocus()
    QTest.keyClick(window.reader, Qt.Key.Key_F, Qt.KeyboardModifier.ControlModifier)
    assert window.main_pages.currentWidget() is window.reader_page
    assert window._search_active and window.search_input.hasFocus()


def test_bookmarks_show_text_or_note_and_keep_the_anchor_after_resizing(window, tmp_path):
    open_sample(window, tmp_path)
    section = window.book.sections[0]
    anchor = section.text.index("列车", len(section.text) // 2)
    window.open_section(0, anchor)
    QTest.qWait(160)
    old_page = window.reader.page
    window.add_bookmark()
    item = window.bookmarks.item(0)
    assert item.text().splitlines() == [section.title, "列车经过海边的车站。"]
    stored = window.store.state["bookmarks"][window.book.id][0]
    assert stored["offset"] == anchor and stored["label"] == section.title
    window.open_section(1, 0)
    window.resize(608, 490)
    QTest.qWait(250)
    QTest.mouseClick(window.bookmarks.viewport(), Qt.MouseButton.LeftButton,
                     pos=window.bookmarks.visualItemRect(item).center())
    assert window.section_index == 0 and window.reader.offset == anchor
    assert window.reader.page != old_page and "第 " not in item.text()
    note = "还有几站？\n" + "等下一班车。" * 90
    window.set_bookmark_note(0, note)
    QTest.qWait(60)
    item = window.bookmarks.item(0)
    assert item.text().count("\n") == 1 and item.text().splitlines()[1].startswith("还有几站？")
    assert "等下一班车。" in item.toolTip()
    assert not window.bookmarks.horizontalScrollBar().isVisible()
    assert window.bookmarks.horizontalScrollBar().maximum() == 0
    assert StateStore(tmp_path / "library").state["bookmarks"][window.book.id][0]["note"] == note
    window.set_bookmark_note(0, "  ")
    assert "列车经过海边的车站。" in window.bookmarks.item(0).text()


def test_old_bookmark_labels_and_image_only_sections_need_no_migration(window, tmp_path):
    open_sample(window, tmp_path)
    records = [
        dict(section_id=s.id, offset=0, label=f"{s.title} · 第 99 页", note="", created="old")
        for s in window.book.sections
    ]
    records.append(dict(section_id="gone", offset=0, label="旧书签", note="旧笔记", created="old"))
    window.store.state["bookmarks"][window.book.id] = records
    window.book.sections[1].text = "\ufffc"
    window._refresh_bookmarks()
    window.reading_tabs.setCurrentIndex(window._tab_bookmarks)
    QTest.qWait(80)
    assert "第 99 页" not in window.bookmarks.item(0).text()
    assert window.bookmarks.item(1).text().splitlines()[1] == "图片页"
    assert "\ufffc" not in window.bookmarks.item(1).toolTip()
    assert window.bookmarks.item(2).text() == "旧书签\n旧笔记"
    assert window.bookmarks.horizontalScrollBar().maximum() == 0
    assert window.save_state()
    saved = StateStore(tmp_path / "library").state["bookmarks"][window.book.id]
    assert saved == records and "第 99 页" in saved[0]["label"]


def test_grid_uses_available_width_and_keeps_the_current_book(window, tmp_path, monkeypatch):
    paths = [tmp_path / f"车站来信第{index}卷.txt" for index in range(12)]
    for path in paths:
        path.write_text("第一章\n潮水退了，车就来了。", encoding="utf-8")
    window.add_book_paths(paths)
    window.show_shelf_page()
    shelf = window.shelf
    shelf._select_scope("all")
    view = shelf.book_view
    original = view.item(2)
    book_id = original.data(Qt.ItemDataRole.UserRole)
    view.setCurrentItem(original)
    for width, columns in ((800, 4), (380, 2), (490, 3), (800, 4)):
        window.resize(width, 650)
        QTest.qWait(70)
        rects = [view.visualItemRect(view.item(i)) for i in range(columns + 1)]
        assert rects[0].top() == rects[-2].top() < rects[-1].top()
        assert rects[-2].right() < view.viewport().width()
        assert view.viewport().width() - rects[-2].right() < 24
        assert view.currentItem() is original
        assert not view.horizontalScrollBar().isVisible()
    clicks = []
    monkeypatch.setattr(shelf, "_show_book_context_menu", lambda view, pos: clicks.append(view.itemAt(pos)))
    more = shelf._book_delegate.more_button_rect(view.visualItemRect(original))
    QTest.mouseClick(view.viewport(), Qt.MouseButton.LeftButton, pos=more.center())
    assert clicks == [original]
    shelf.list_btn.click()
    QTest.qWait(50)
    assert view.visualItemRect(view.item(0)).height() == shelf._book_delegate.LIST_ROW_HEIGHT
    assert view.currentItem().data(Qt.ItemDataRole.UserRole) == book_id
    shelf.grid_btn.click()
    QTest.qWait(50)
    assert view.visualItemRect(view.item(0)).top() == view.visualItemRect(view.item(3)).top()
    assert view.currentItem().data(Qt.ItemDataRole.UserRole) == book_id


def test_cover_title_wraps_without_partial_lines_or_broken_unicode(app):
    from quietreader.ui.covers import _cover_title_lines

    font = QFont("Microsoft YaHei UI")
    font.setPixelSize(15)
    metrics = QFontMetrics(font)
    title = "远行的人寄来一封没有落款的信"
    for text in (title, "灯塔\U0001f30a与车站", "QuietReader", "短篇"):
        lines = _cover_title_lines(text, font, 104)
        assert "".join(lines) == text and 1 <= len(lines) <= 3
        assert all(metrics.horizontalAdvance(line) <= 104 for line in lines)
    for text in (title * 10, "WayToTheSea" * 20, "Sea and Sky " * 20):
        lines = _cover_title_lines(text, font, 104)
        assert len(lines) == 3 and lines[-1].endswith("…")
        assert all(metrics.horizontalAdvance(line) <= 104 for line in lines)


def test_narrow_typography_fits_all_five_controls_and_keeps_live_settings(window, tmp_path):
    open_sample(window, tmp_path)
    window.resize(420, 570)
    window.show_settings("reading")
    QTest.qWait(120)
    page = window.settings_page
    assert page.narrow_section_combo.isVisible()
    heading = page.section_pages["reading"].findChild(QLabel, "settingsPageTitle")
    assert page.scroll.verticalScrollBar().maximum() == 0
    assert not heading.isVisible()
    assert page.auto_save_note.isVisible() and page.reset_button.isVisible()
    viewport = page.scroll.viewport()
    assert len(page.typo_sliders) == 5
    for slider in page.typo_sliders.values():
        for control in (slider.minus_btn, slider.slider, slider.plus_btn, slider.value_label):
            assert control.isVisible()
            assert viewport.rect().contains(control.mapTo(viewport, control.rect().bottomRight()))
    page.typo_sliders["padding"].plus_btn.click()
    assert window.settings.padding == Settings().padding + 2
    QTest.qWait(window.save_timer.interval() + 100)
    assert window.store.state["settings"]["padding"] == window.settings.padding
    page.reset_button.click()
    assert window.settings.padding == Settings().padding
    QTest.qWait(window.save_timer.interval() + 100)
    assert window.store.state["settings"]["padding"] == Settings().padding
    window.resize(380, 360)
    QTest.qWait(80)
    assert page.scroll.verticalScrollBar().maximum() > 0
    assert page.reset_button.isVisible()
    page.select_section("storage")
    assert page.section_pages["storage"].findChild(QLabel, "settingsPageDesc").isVisible()
    page.select_section("reading")
    window.resize(900, 660)
    QTest.qWait(80)
    assert page.rail.isVisible() and heading.isVisible()
    assert not page.narrow_section_combo.isVisible()
