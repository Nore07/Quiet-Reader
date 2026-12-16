import os
os.environ.setdefault("QT_QPA_PLATFORM", "offscreen")

from PySide6.QtWidgets import QApplication

from quietreader import __main__ as entry
from quietreader.persistence.store import StateStore
from quietreader.ui.settings_page import SettingsPage


def test_activation_frame_carries_only_a_local_book(tmp_path):
    book = tmp_path / "一封信.txt"
    book.write_text("第一章", encoding="utf-8")
    command = entry._activation_message(book)
    assert entry._activation_path(command) == book
    assert entry._activation_path(command[:-1]) is None
    assert entry._activation_path(b"show") is None
    assert entry._activation_message(None) == b"show"
    assert entry._activation_message(tmp_path / "x.exe") == b"show"


def test_diagnostics_only_copy_nonidentifying_counts(tmp_path):
    app = QApplication.instance() or QApplication([])
    store = StateStore(tmp_path)
    store.state["books"] = [{"path": "private-path.txt", "title": "private-title", "id": "private-id"}]
    store.state["term_notes"] = {"id": [{"term": "private-term", "note": "private-note"}]}
    page = SettingsPage(store)
    page.diagnostics_button.click()
    text = app.clipboard().text()
    assert "QuietReader" in text and "books=1" in text
    assert "private-" not in text and str(tmp_path) not in text
    page.close()
