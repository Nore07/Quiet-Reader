"""Add aliases from selected text in a disposable book, including in Focus mode."""
from copy import deepcopy
import os

os.environ.setdefault("QT_QPA_PLATFORM", "offscreen")

import pytest
from PySide6.QtCore import QPoint, Qt, QTimer
from PySide6.QtGui import QTextCursor
from PySide6.QtTest import QTest
from PySide6.QtWidgets import QApplication

from quietreader.content.local import load_book
from quietreader.persistence.store import MAX_TERM_NOTES, MAX_TERM_TEXT, StateStore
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
    win.resize(410, 480)
    win.show()
    file = tmp_path / "渡口.txt"
    file.write_text("第一章 晚潮\n" + "小舟说他就是陆行舟，又叫阿舟。\n" * 2
                    + "山" * (MAX_TERM_TEXT + 1), encoding="utf-8")
    record = win.add_book_paths([file])[0]
    win._loaded(load_book(record["path"]))
    QTest.qWait(210)
    yield win
    win.shutdown()
    win.deleteLater()
    app.processEvents()


def selected_menu(window, text):
    reader = window.reader
    start = reader.text.index(text)
    reader.selection.setPosition(reader._offset_map.to_qt(start))
    reader.selection.setPosition(reader._offset_map.to_qt(start + len(text)), QTextCursor.MoveMode.KeepAnchor)
    menu = reader.build_context_menu(QPoint())
    return {action.text(): action for action in menu.actions() if action.text()}


def test_menu_only_offers_alias_for_an_unclaimed_selection(window):
    label = "添加为已有词条的别名…"
    assert label not in selected_menu(window, "小舟")
    assert window.upsert_term_note("陆行舟", "船长", aliases=["阿舟"])
    unknown = selected_menu(window, "小舟")
    assert label in unknown and "添加词条标注…" in unknown
    for name in ("陆行舟", "阿舟"):
        known = selected_menu(window, name)
        assert label not in known and "编辑词条标注…" in known
    assert label not in selected_menu(window, "山" * (MAX_TERM_TEXT + 1))
    window.reader.selection.clearSelection()
    assert label not in [a.text() for a in window.reader.build_context_menu(QPoint()).actions()]


def test_focus_add_alias_from_context_menu_and_reload(window, tmp_path):
    assert window.upsert_term_note("陆行舟", "船长\n住在渡口。", aliases=["阿舟", "Luke"])
    assert window.upsert_term_note("陆青", "船长的妹妹")
    before = deepcopy(window.get_term_notes())
    window.toggle_focus()
    QTest.qWait(210)
    position = (window.section_index, window.reader.offset, window.reader.page)
    action = selected_menu(window, "小舟")["添加为已有词条的别名…"]
    seen = []

    def choose_alias():
        dialog = QApplication.activeModalWidget()
        try:
            dialog.filter_input.setText("LUKE")
            seen.append((window.focus_mode, dialog.selected_term()))
            QTest.keyClick(dialog.filter_input, Qt.Key.Key_Return)
        finally:
            if dialog and dialog.isVisible():
                dialog.reject()

    QTimer.singleShot(40, choose_alias)
    action.trigger()
    assert seen == [(True, "陆行舟")]
    assert window.focus_mode and not window.sidebar.isVisible()
    assert (window.section_index, window.reader.offset, window.reader.page) == position
    assert not window.reader.selection.hasSelection()
    assert window.reader._term_lookup["小舟"] is window.reader._term_lookup["陆行舟"]
    start, end, record = window.reader._term_span_at(window.reader.text.index("小舟"))
    assert record["term"] == "陆行舟"
    window.reader.term_hovered.emit(record, window.reader.term_span_rect(start, end), "小舟")
    assert window.term_hover_card.current_term == "陆行舟"
    assert window.term_hover_card.current_note == "船长\n住在渡口。"
    assert window.toast.isVisible() and "小舟" in window.toast.label.text()
    before[1]["aliases"].append("小舟")
    assert window.get_term_notes() == before
    assert StateStore(tmp_path / "library").state["term_notes"][window.book.id] == before


def test_alias_rejects_collisions_and_rolls_back_write_failures(window, monkeypatch):
    assert window.upsert_term_note("陆行舟", "船长", aliases=["Luke"])
    assert window.upsert_term_note("陆青", "船长的妹妹")
    window.toggle_focus()
    before = deepcopy(window.get_term_notes())
    for invalid in ("陆青", "陆行舟", "lUkE", " ", "小舟;别名", "小舟；别名", "山" * (MAX_TERM_TEXT + 1)):
        assert not window.add_term_alias("陆青", invalid)
    assert not window.add_term_alias("不存在", "小舟")
    assert window.get_term_notes() == before
    with monkeypatch.context() as patch:
        patch.setattr(window.store, "save", lambda: False)
        assert not window.add_term_alias("陆行舟", "小舟")
        assert "保存失败" in window.toast.label.text()
    assert window.get_term_notes() == before
    assert "小舟" not in window.reader._term_lookup
    for flag in ("read_only", "term_notes_read_only"):
        with monkeypatch.context() as patch:
            patch.setattr(window.store, flag, True)
            assert not window.add_term_alias("陆行舟", "小舟")
            assert not window.open_term_alias_dialog("小舟")
    assert window.get_term_notes() == before


def test_alias_at_term_capacity_only_updates_the_target(window):
    rows = [dict(term=f"名字{i}", aliases=[], note="旧说明", created="old") for i in range(MAX_TERM_NOTES)]
    rows[-1]["note"] = "保留迁移的原文" * 200
    window.store.state["term_notes"][window.book.id] = rows
    before = deepcopy(rows)
    assert window.add_term_alias(rows[-1]["term"], " 小舟  ")
    before[-1]["aliases"] = ["小舟"]
    assert window.get_term_notes() == before


def test_picker_prefers_matching_names_and_esc_only_closes_picker(window):
    assert window.upsert_term_note("陆行舟", "摆渡人", aliases=["阿舟"])
    assert window.upsert_term_note("林秋", "陆行舟的妹妹，也叫他阿舟")
    window.toggle_focus()
    QTest.qWait(210)
    before = deepcopy(window.get_term_notes())
    action = selected_menu(window, "小舟")["添加为已有词条的别名…"]
    seen = []

    def try_filter():
        dialog = QApplication.activeModalWidget()
        try:
            for text in ("陆行舟", "阿舟", "摆渡人", "找不到"):
                dialog.filter_input.setText(text)
                seen.append((dialog.selected_term(), dialog.add_button.isEnabled()))
            QTest.keyClick(dialog.filter_input, Qt.Key.Key_Return)
            seen.append(dialog.isVisible())
            QTest.keyClick(dialog.filter_input, Qt.Key.Key_Escape)
            seen.append(dialog.isVisible())
        finally:
            if dialog and dialog.isVisible():
                dialog.reject()

    QTimer.singleShot(40, try_filter)
    action.trigger()
    assert seen == [("陆行舟", True)] * 3 + [("", False), True, False]
    assert window.focus_mode and window.reader.selection.selectedText() == "小舟"
    assert window.get_term_notes() == before


def test_double_click_links_without_changing_sidebar_and_alias_stays_in_sync(window):
    assert window.upsert_term_note("陆行舟", "渡口船长", aliases=["阿舟"])
    assert window.upsert_term_note("陆青", "造船师傅")
    previous_tab = window.reading_tabs.currentIndex()
    seen = []

    def double_click():
        dialog = QApplication.activeModalWidget()
        try:
            view = dialog.term_list
            dialog.filter_input.setText("陆")
            QTest.keyClick(dialog.filter_input, Qt.Key.Key_Down)
            seen.append(dialog.selected_term())
            QTest.keyClick(dialog.filter_input, Qt.Key.Key_Up)
            seen.append(dialog.selected_term())
            where = view.visualItemRect(view.item(1)).center()
            QTest.mouseClick(view.viewport(), Qt.MouseButton.LeftButton, pos=where)
            QTest.mouseDClick(view.viewport(), Qt.MouseButton.LeftButton, pos=where)
        finally:
            if dialog and dialog.isVisible():
                dialog.reject()

    QTimer.singleShot(40, double_click)
    assert window.open_term_alias_dialog("小舟")
    assert seen == ["陆行舟", "陆青"]
    assert window.reading_tabs.currentIndex() == previous_tab
    assert window.reader._term_lookup["小舟"]["term"] == "陆行舟"
    assert window.upsert_term_note("陆行舟", "新说明", original_term="陆行舟", aliases=["阿舟", "小舟"])
    assert window.reader._term_lookup["小舟"]["note"] == "新说明"
    assert window.reader._term_lookup["小舟"] is window.reader._term_lookup["阿舟"]
    assert "编辑词条标注…" in selected_menu(window, "小舟")


def test_switching_books_during_choice_cannot_link_in_another_book(window, tmp_path):
    assert window.upsert_term_note("陆行舟", "第一个人")
    first_id = window.book.id
    other = tmp_path / "来信.txt"
    other.write_text("陆行舟是收到信的人。", encoding="utf-8")
    second = window.add_book_paths([other])[0]

    def switch_book():
        dialog = QApplication.activeModalWidget()
        try:
            window._loaded(load_book(second["path"]))
            window.upsert_term_note("陆行舟", "第二个人")
            dialog.accept()
        finally:
            if dialog and dialog.isVisible():
                dialog.reject()

    QTimer.singleShot(40, switch_book)
    assert not window.open_term_alias_dialog("小舟")
    assert window.book.id != first_id
    assert not window.get_term_notes(first_id)[0]["aliases"]
    assert not window.get_term_notes()[0]["aliases"]


def search_hits(window):
    for _ in range(150):
        if window._book_search_request is None and window._book_search_cancel_event is None:
            return [window.book.sections[i].text[start:end] for i, start, end in window._search_matches]
        QTest.qWait(20)
    pytest.fail("Book search did not finish")


def test_search_from_alias_or_list_includes_all_names_but_ctrl_f_is_literal(window):
    assert window.upsert_term_note("陆行舟", "船长", aliases=["阿舟", "小舟"])
    reader = window.reader
    start = reader.text.index("小舟")
    menu = reader.build_context_menu(reader.term_span_rect(start, start + 2).center())
    action = next(a for a in menu.actions() if "搜索" in a.text())
    assert "陆行舟" in action.text() and "别名" in action.text()
    action.trigger()
    expected = ["小舟", "陆行舟", "阿舟"] * 2
    assert search_hits(window) == expected
    assert window.search_input.text() == "陆行舟"
    assert window.search_alias_label.isVisible()
    assert window.search_preview.isVisible()
    QTest.keyClick(window.search_input, Qt.Key.Key_Return)
    assert window._search_index == 1
    window.resize(880, 600)
    QTest.qWait(220)
    assert window.search_alias_label.isVisible() and window._search_index == 1
    QTest.keyClick(window.search_input, Qt.Key.Key_F, Qt.KeyboardModifier.ControlModifier)
    assert search_hits(window) == ["陆行舟"] * 2
    assert not window.search_alias_label.isVisible()
    window.close_book_search()
    window.term_notes_list.itemDoubleClicked.emit(window.term_notes_list.item(0))
    assert search_hits(window) == expected
    window.search_input.setText("小舟")
    assert search_hits(window) == ["小舟"] * 2
    assert not window.search_alias_label.isVisible()
    window.open_book_search(initial_query="陆行舟")
    assert search_hits(window) == ["陆行舟"] * 2


def test_term_search_uses_longest_literal_names_across_chapters_and_tracks_edits(window, tmp_path):
    other = tmp_path / "别称.txt"
    other.write_text("第一章 起点\n🌊海风起。海。A+B，aaab。\n第二章 终点\na+b。海风。", encoding="utf-8")
    second = window.add_book_paths([other])[0]
    window._loaded(load_book(second["path"]))
    assert window.upsert_term_note("海", "记号", aliases=["海风", "A+B"])
    window.term_notes_list.itemDoubleClicked.emit(window.term_notes_list.item(0))
    assert search_hits(window) == ["海风", "海", "A+B", "a+b", "海风"]
    assert window._search_section_match_ranges == {0: (0, 3), 1: (3, 5)}
    window._go_to_search_match(3)
    assert window.section_index == 1 and window.reader.offset == 0
    assert window.upsert_term_note("海", "记号", original_term="海", aliases=["海风"])
    assert search_hits(window) == ["海风", "海", "海风"]
    assert window.section_index == 1 and window.reader.offset == 0
    assert window.remove_term_note("海")
    assert search_hits(window) == ["海"] * 3
    assert not window.search_alias_label.isVisible()


def test_term_search_without_aliases_and_switching_books(window, tmp_path):
    assert window.upsert_term_note("陆行舟", "船长")
    window.term_notes_list.itemDoubleClicked.emit(window.term_notes_list.item(0))
    assert search_hits(window) == ["陆行舟"] * 2
    assert not window.search_alias_label.isVisible()
    assert window.add_term_alias("陆行舟", "小舟")
    assert search_hits(window) == ["小舟", "陆行舟"] * 2
    other = tmp_path / "来信.txt"
    other.write_text("小舟。陆行舟。", encoding="utf-8")
    window._loaded(load_book(window.add_book_paths([other])[0]["path"]))
    window.open_book_search(initial_query="陆行舟")
    assert search_hits(window) == ["陆行舟"]
    assert not window.search_alias_label.isVisible()


@pytest.mark.parametrize("focus", [False, True])
def test_undo_alias_keeps_note_previous_names_and_reading_position(window, tmp_path, focus):
    assert window.upsert_term_note("陆行舟", "船长\n住在渡口。", aliases=["阿舟", "Luke"])
    before = deepcopy(window.get_term_notes())
    if focus:
        window.toggle_focus()
        QTest.qWait(200)
    position = (window.section_index, window.reader.offset, window.reader.page)
    assert window.add_term_alias("陆行舟", "小舟")
    action = window.toast.action_button
    assert action.isVisible() and action.text() == "撤销"
    assert window.toast.timer.isActive()
    QTest.mouseClick(action, Qt.MouseButton.LeftButton)
    assert not action.isVisible() and "已撤销" in window.toast.label.text()
    assert window.focus_mode == focus
    assert (window.section_index, window.reader.offset, window.reader.page) == position
    assert "小舟" not in window.reader._term_lookup
    assert window.get_term_notes() == before
    assert StateStore(tmp_path / "library").state["term_notes"][window.book.id] == before


def test_stale_alias_undo_cannot_modify_a_later_edit_or_another_book(window, tmp_path):
    assert window.upsert_term_note("陆行舟", "船长")
    window.toggle_focus()
    assert window.add_term_alias("陆行舟", "小舟")
    assert window.toast.action_button.isVisible()
    assert window.upsert_term_note("陆行舟", "新说明", original_term="陆行舟", aliases=["小舟"])
    assert not window.toast.action_button.isVisible()
    window.toast.action_button.click()
    assert window.get_term_notes()[0]["aliases"] == ["小舟"]
    assert window.get_term_notes()[0]["note"] == "新说明"
    assert window.add_term_alias("陆行舟", "阿舟")
    old_id = window.book.id
    same = deepcopy(window.get_term_notes())
    other = tmp_path / "另一册.txt"
    other.write_text("阿舟也是陆行舟。", encoding="utf-8")
    second = window.add_book_paths([other])[0]
    window.store.state["term_notes"][second["id"]] = deepcopy(same)
    window._loaded(load_book(second["path"]))
    assert not window.toast.action_button.isVisible()
    window.toast.action_button.click()
    assert window.get_term_notes() == window.get_term_notes(old_id) == same


def test_only_latest_alias_can_be_undone_and_failed_save_changes_nothing(window, monkeypatch, tmp_path):
    assert window.upsert_term_note("陆行舟", "船长")
    assert window.add_term_alias("陆行舟", "小舟")
    assert window.add_term_alias("陆行舟", "阿舟")
    window.toast.action_button.click()
    assert window.get_term_notes()[0]["aliases"] == ["小舟"]
    assert window.add_term_alias("陆行舟", "阿舟")
    before = deepcopy(window.get_term_notes())
    with monkeypatch.context() as patch:
        patch.setattr(window.store, "save", lambda: False)
        window.toast.action_button.click()
        assert "保存失败" in window.toast.label.text()
    assert "阿舟" in window.reader._term_lookup
    assert window.get_term_notes() == before
    assert StateStore(tmp_path / "library").state["term_notes"][window.book.id] == before
    assert window.add_term_alias("陆行舟", "Luke")
    window.toast.timer.timeout.emit()
    assert not window.toast.action_button.isVisible()
    window.toast.action_button.click()
    assert "Luke" in window.get_term_notes()[0]["aliases"]
