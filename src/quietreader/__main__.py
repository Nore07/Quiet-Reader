import argparse
import hashlib
from pathlib import Path
import sys
from time import monotonic, sleep

from PySide6.QtCore import QLockFile, QStandardPaths, QTimer
from PySide6.QtNetwork import QLocalServer, QLocalSocket
from PySide6.QtWidgets import QApplication, QMessageBox

from quietreader.library.shelf import SUPPORTED_SUFFIXES
from quietreader.persistence.data_paths import (
    application_data_directory,
    legacy_migration_needed,
    migrate_legacy_data,
    remap_relocated_shelf_paths,
)
from quietreader.persistence.store import StateStore
from quietreader.ui.window import MainWindow
from quietreader.i18n import tr


def _instance_server_name(directory: Path) -> str:
    identity = str(directory.resolve()).casefold().encode("utf-8")
    return "QuietReader-" + hashlib.sha256(identity).hexdigest()[:24]


_MAX_MESSAGE = 32768
_ACTIVATION_TIMEOUT = 5.0


def _activation_message(file):
    if not file:
        return b"show"
    path = Path(file).expanduser().absolute()
    if str(path).startswith(("\\\\", "//")) or path.suffix.lower() not in SUPPORTED_SUFFIXES:
        return b"show"
    payload = str(path).encode("utf-8")
    if len(payload) > _MAX_MESSAGE - 8:
        return b"show"
    return b"open" + len(payload).to_bytes(4) + payload


def _activation_path(message):
    if (not message.startswith(b"open") or not 8 < len(message) <= _MAX_MESSAGE
            or int.from_bytes(message[4:8]) != len(message) - 8):
        return None
    try:
        path = Path(message[8:].decode("utf-8"))
        if path.is_absolute() and _activation_message(path) == message and path.is_file():
            return path
    except (OSError, ValueError, RuntimeError):
        pass
    return None


def _wake_running_instance(server_name: str, file=None) -> bool:
    message = _activation_message(file)
    deadline = monotonic() + _ACTIVATION_TIMEOUT

    def remaining_ms():
        return max(0, int((deadline - monotonic()) * 1000))

    # The owner can hold the lock before it starts listening. Only retry
    # connections, never a command whose delivery is uncertain.
    while remaining_ms():
        socket = QLocalSocket()
        socket.connectToServer(server_name)
        if socket.waitForConnected(min(500, remaining_ms())):
            break
        socket.abort()
        sleep(0.05)
    else:
        return False
    try:
        if socket.write(message) != len(message):
            return False
        socket.flush()
        while socket.bytesToWrite():
            if not remaining_ms() or not socket.waitForBytesWritten(remaining_ms()):
                return False
        if message == b"show":
            return True  # Older readers also support this one-way command.
        if not socket.bytesAvailable() and not socket.waitForReadyRead(remaining_ms()):
            return False
        return bytes(socket.read(1)) == b"+"
    finally:
        socket.disconnectFromServer()


def main():
    parser = argparse.ArgumentParser(description="QuietReader 本地 TXT / EPUB / PDF 阅读器")
    parser.add_argument("file", nargs="?", help="打开的 TXT / EPUB / PDF 文件")
    parser.add_argument("--data-dir", type=Path, help="指定独立的本地用户数据目录")
    args = parser.parse_args()
    app = QApplication(sys.argv[:1])
    app.setApplicationName("QuietReader")
    app.setOrganizationName("QuietReader")
    app.setQuitOnLastWindowClosed(False)
    directory = args.data_dir.expanduser().resolve() if args.data_dir else application_data_directory()
    try:
        directory.mkdir(parents=True, exist_ok=True)
    except OSError:
        QMessageBox.critical(None, tr("无法启动"), tr("无法创建阅读器数据目录，请检查权限或使用 --data-dir 指定目录。"))
        return 1
    lock = QLockFile(str(directory / "quietreader.lock"))
    lock.setStaleLockTime(0)
    server_name = _instance_server_name(directory)
    if not lock.tryLock(100):
        if _wake_running_instance(server_name, args.file):
            return 0
        message = ("未能确认书籍已转交，请在已打开的阅读器中查看或手动添加。"
                   if args.file else "同一数据目录的阅读器已在运行，请从托盘显示窗口。")
        QMessageBox.information(None, tr("QuietReader 已在运行"), tr(message))
        return 1 if args.file else 0
    if args.data_dir is None:
        legacy_directory = Path(QStandardPaths.writableLocation(QStandardPaths.StandardLocation.AppLocalDataLocation))
        if legacy_migration_needed(legacy_directory, directory):
            legacy_lock = QLockFile(str(legacy_directory / "quietreader.lock"))
            legacy_lock.setStaleLockTime(0)
            if not legacy_lock.tryLock(100):
                lock.unlock()
                QMessageBox.information(None, tr("QuietReader 正在使用旧数据目录"), tr("旧版阅读器仍在使用旧数据目录，请先关闭后再启动。"))
                return 1
            try:
                migrate_legacy_data(legacy_directory, directory)
            except OSError as error:
                lock.unlock()
                QMessageBox.critical(None, tr("无法启动"), tr("旧版数据迁移失败：{error}。旧数据仍保留在原位置。", error=str(error)))
                return 1
            finally:
                legacy_lock.unlock()

    # The file lock guarantees there is no active owner for this data
    # directory, so it is safe to clear a stale local-server endpoint.
    QLocalServer.removeServer(server_name)
    activation_server = QLocalServer(app)
    activation_server.setSocketOptions(QLocalServer.SocketOption.UserAccessOption)
    activation_server.listen(server_name)
    window_ref = {"window": None}
    requested = []
    dispatch = QTimer(app, singleShot=True, interval=100)

    def open_requested():
        window = window_ref["window"]
        if not window or window.closed or not requested:
            return
        if not window.loading:
            window.start_shelf_import([requested.pop(0)], open_after=True)
        if requested:
            dispatch.start()

    dispatch.timeout.connect(open_requested)

    def accept_activation():
        while activation_server.hasPendingConnections():
            client = activation_server.nextPendingConnection()
            client.setReadBufferSize(_MAX_MESSAGE + 1)
            client.disconnected.connect(client.deleteLater)
            expiry = QTimer(client, singleShot=True, interval=2500)
            expiry.timeout.connect(client.abort)
            expiry.start()

            incoming = bytearray()

            def receive_command(socket=client, buffer=incoming):
                buffer.extend(bytes(socket.read(_MAX_MESSAGE + 1 - len(buffer))))
                if len(buffer) < 4:
                    return
                if buffer.startswith(b"open"):
                    if len(buffer) < 8:
                        return
                    size = 8 + int.from_bytes(buffer[4:8])
                    if len(buffer) < size <= _MAX_MESSAGE:
                        return
                path = _activation_path(buffer)
                window = window_ref["window"]
                if buffer == b"show" or path:
                    if window is not None:
                        window.reveal()
                    if (path and window and not window.closed and not window.store.read_only
                            and len(requested) < 32):
                        requested.append(path)
                        dispatch.start()
                        socket.write(b"+")
                        socket.flush()
                socket.disconnectFromServer()

            client.readyRead.connect(receive_command)
            if client.bytesAvailable():
                receive_command()

    activation_server.newConnection.connect(accept_activation)
    app._quietreader_release_lock = lock.unlock
    store = StateStore(directory)
    if not store.read_only and remap_relocated_shelf_paths(store.state, directory):
        try:
            saved = store.save()
        except OSError:
            store.warning = "书架路径已在本次运行中修复，但未能保存；请检查数据目录权限并重启。"
        else:
            if saved is False:
                store.warning = store.save_error
    window = MainWindow(store)
    window_ref["window"] = window
    app.aboutToQuit.connect(window.shutdown)
    app.commitDataRequest.connect(lambda *_: window.save_state())
    window.show()
    QTimer.singleShot(0, window.reveal)
    QTimer.singleShot(1500, window.check_for_updates_automatically)
    if args.file:
        requested.insert(0, args.file)
    QTimer.singleShot(0, open_requested if requested else window.restore_last)
    try:
        return app.exec()
    finally:
        dispatch.stop()
        activation_server.close()
        lock.unlock()


if __name__ == "__main__":
    raise SystemExit(main())
