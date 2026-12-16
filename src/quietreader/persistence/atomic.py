"""Replace a file only after flushing the new contents to disk."""
import os
from pathlib import Path
import tempfile
from time import sleep


def retry_busy(operation, *args, **kwargs):
    # A virus scanner or another reader can briefly deny replacement on Windows.
    for delay in (0.01, 0.025, 0.05):
        try:
            return operation(*args, **kwargs)
        except PermissionError:
            sleep(delay)
    return operation(*args, **kwargs)


def replace_bytes(path: Path, content: bytes):
    with tempfile.NamedTemporaryFile(dir=path.parent, delete=False) as stream:
        temporary = Path(stream.name)
        try:
            stream.write(content)
            stream.flush()
            os.fsync(stream.fileno())
        except OSError:
            stream.close()
            temporary.unlink(missing_ok=True)
            raise
    try:
        retry_busy(os.replace, temporary, path)
    finally:
        temporary.unlink(missing_ok=True)
