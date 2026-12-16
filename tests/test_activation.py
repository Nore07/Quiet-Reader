import os
from pathlib import Path
import subprocess
import sys
import time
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


def test_handover_while_first_window_is_initializing(tmp_path):
    # Use a separate event loop and no desktop hooks. A slow first window must
    # not make a second cold launch silently lose its command.
    app = QApplication.instance() or QApplication([])
    data = tmp_path / "data"
    book = tmp_path / "第二本.txt"
    book.write_text("第二章", encoding="utf-8")
    child = """
import sys
import time
from pathlib import Path
from quietreader import __main__ as entry
class SlowWindow:
    closed = loading = False
    def __init__(self, store):
        self.store = store
        Path("starting").touch()
        time.sleep(1.0)
        entry.QTimer.singleShot(5000, entry.QApplication.instance().quit)
    def idle(self, *args):
        pass
    shutdown = show = reveal = restore_last = check_for_updates_automatically = idle
    def start_shelf_import(self, paths, open_after):
        assert open_after
        Path("received").write_text(str(paths[0]), encoding="utf-8")
        entry.QTimer.singleShot(100, entry.QApplication.instance().quit)
entry.MainWindow = SlowWindow
sys.exit(entry.main())
"""
    env = dict(os.environ, PYTHONPATH=str(Path(entry.__file__).resolve().parents[1]),
               QT_QPA_PLATFORM="offscreen")
    process = subprocess.Popen([sys.executable, "-c", child, "--data-dir", str(data)],
                               cwd=tmp_path, env=env)
    try:
        for _ in range(500):
            if (tmp_path / "starting").exists() or process.poll() is not None:
                break
            time.sleep(0.02)
        assert (tmp_path / "starting").exists()
        assert entry._wake_running_instance(entry._instance_server_name(data), book)
        assert process.wait(timeout=8) == 0
        assert (tmp_path / "received").read_text(encoding="utf-8") == str(book)
    finally:
        if process.poll() is None:
            process.terminate()
            process.wait(timeout=5)
