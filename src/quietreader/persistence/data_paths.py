"""Application-relative data paths and migration from the previous location."""

import json
import os
from pathlib import Path
import shutil
import sys
import tempfile

from quietreader.library.shelf import BOOKSHELF_DIR, SUPPORTED_SUFFIXES, UNCLASSIFIED
from quietreader.persistence.legacy import STATE_FILES, TERM_NOTES_FILES, read_state_file


LEGACY_BOOKSHELF_DIR = "书架"
LEGACY_UNCLASSIFIED_DIR = "未分类"
SHELF_NAMES = (LEGACY_BOOKSHELF_DIR, BOOKSHELF_DIR)


def application_root() -> Path:
    if getattr(sys, "frozen", False):
        return Path(sys.executable).resolve().parent
    return Path(__file__).resolve().parents[3]


def application_data_directory() -> Path:
    return application_root() / "data"


def legacy_migration_needed(legacy_directory: Path, destination: Path) -> bool:
    legacy = Path(legacy_directory)
    target = Path(destination)
    try:
        if legacy.resolve() == target.resolve() or target.is_symlink():
            return False
        if target.exists():
            if not target.is_dir():
                return False
            if any(entry.name != "quietreader.lock" for entry in target.iterdir()):
                return False
    except OSError:
        return False

    has_state = any(
        (legacy / name).is_file() and not (legacy / name).is_symlink()
        for name in (*STATE_FILES, *TERM_NOTES_FILES)
    )
    return legacy.is_dir() and (has_state or any(_plain_directory(legacy / name) for name in SHELF_NAMES))


def _plain_directory(path: Path) -> bool:
    return path.is_dir() and not path.is_symlink() and not path.is_junction()


def _copy_bookshelf(source: Path, destination: Path) -> dict[str, str]:
    if not _plain_directory(source):
        return {}

    categories = [entry for entry in source.iterdir() if _plain_directory(entry)]
    categories.sort(key=lambda entry: (entry.name.casefold() != LEGACY_UNCLASSIFIED_DIR.casefold(), entry.name.casefold()))
    target_root = destination / BOOKSHELF_DIR
    category_names: dict[str, str] = {}
    used_names = {p.name.casefold() for p in target_root.iterdir()} if target_root.exists() else set()

    for category in categories:
        desired = UNCLASSIFIED if category.name.casefold() == LEGACY_UNCLASSIFIED_DIR.casefold() else category.name
        target_name = desired
        suffix = 2
        while target_name.casefold() in used_names:
            target_name = f"{desired} ({suffix})"
            suffix += 1
        used_names.add(target_name.casefold())
        category_names[category.name.casefold()] = target_name

        target_category = target_root / target_name
        target_category.mkdir(parents=True, exist_ok=True)
        for book in category.iterdir():
            if book.is_symlink() or not book.is_file() or book.suffix.lower() not in SUPPORTED_SUFFIXES:
                continue
            shutil.copy2(book, target_category / book.name)

    return category_names


def _rewrite_state_paths(
    path: Path,
    old_bookshelf: Path,
    staged_bookshelf: Path,
    final_bookshelf: Path,
    category_names: dict[str, str],
) -> None:
    try:
        state = read_state_file(path)
        old_root = old_bookshelf.resolve()
    except (OSError, ValueError, TypeError, RecursionError):
        # Preserve a damaged primary as-is for the backup selection logic.
        return
    if state is None:
        return

    changed = False
    books = state.get("books")
    if isinstance(books, list):
        for record in books:
            if not isinstance(record, dict) or not isinstance(record.get("path"), str):
                continue
            try:
                old_path = Path(record["path"]).resolve()
                relative = old_path.relative_to(old_root)
            except (OSError, ValueError, RuntimeError):
                continue
            if len(relative.parts) != 2:
                continue
            category = category_names.get(relative.parts[0].casefold())
            if category is None:
                continue
            staged_path = staged_bookshelf / category / relative.parts[1]
            if not staged_path.is_file():
                continue

            # The original ID also keys progress, annotations, histories and
            # rollback files. Re-hashing it here could overwrite other records.
            record["path"] = str((final_bookshelf / category / relative.parts[1]).resolve())
            record["stable_id"] = True
            changed = True

    if changed:
        path.write_text(json.dumps(state, ensure_ascii=False, separators=(",", ":")),
                        encoding="utf-8", errors="backslashreplace")


def migrate_legacy_data(legacy_directory: Path, destination: Path) -> bool:
    """Copy legacy settings and books into an empty app-root data folder."""
    legacy = Path(legacy_directory)
    target = Path(destination)
    if not legacy_migration_needed(legacy, target):
        return False

    target.parent.mkdir(parents=True, exist_ok=True)
    with tempfile.TemporaryDirectory(prefix=".quietreader-migration-", dir=target.parent) as temporary:
        staged = Path(temporary) / "data"
        staged.mkdir()

        for name in (*STATE_FILES, *TERM_NOTES_FILES):
            source = legacy / name
            if source.is_file() and not source.is_symlink():
                shutil.copy2(source, staged / name)

        for folder in SHELF_NAMES:
            old_bookshelf = legacy / folder
            category_names = _copy_bookshelf(old_bookshelf, staged)
            if category_names:
                for name in STATE_FILES:
                    _rewrite_state_paths(
                        staged / name, old_bookshelf, staged / BOOKSHELF_DIR,
                        target / BOOKSHELF_DIR, category_names,
                    )

        if target.exists():
            if target.is_symlink() or not target.is_dir():
                return False
            existing = list(target.iterdir())
            if any(entry.name != "quietreader.lock" for entry in existing):
                return False
            if existing:
                moved: list[Path] = []
                try:
                    for entry in staged.iterdir():
                        destination_entry = target / entry.name
                        if destination_entry.exists():
                            raise FileExistsError(destination_entry)
                        os.replace(entry, destination_entry)
                        moved.append(destination_entry)
                except OSError:
                    for entry in reversed(moved):
                        try:
                            os.replace(entry, staged / entry.name)
                        except OSError:
                            pass
                    raise
            else:
                target.rmdir()
                os.replace(staged, target)
        else:
            os.replace(staged, target)
    return True


def remap_relocated_shelf_paths(state: dict, data_directory: Path) -> bool:
    """Rebase saved book paths when a copied app-root data folder is relocated."""
    if not isinstance(state, dict) or not isinstance(state.get("books"), list):
        return False

    shelf_root = Path(data_directory) / BOOKSHELF_DIR
    if shelf_root.is_symlink() or shelf_root.is_junction() or not shelf_root.is_dir():
        return False
    try:
        resolved_shelf_root = shelf_root.resolve(strict=True)
        entries = list(shelf_root.iterdir())
    except OSError:
        return False

    categories = {}
    for entry in entries:
        if entry.is_symlink() or entry.is_junction() or not entry.is_dir():
            continue
        key = entry.name.casefold()
        if key in categories:
            categories[key] = None
        else:
            categories[key] = entry.name

    changed = False
    for record in state["books"]:
        if not isinstance(record, dict) or not isinstance(record.get("path"), str):
            continue
        try:
            old_path = Path(record["path"]).expanduser()
            if not old_path.is_absolute():
                continue
            parts = old_path.parts
            bookshelf_index = next(
                (
                    index for index, part in enumerate(parts)
                    if part.casefold() in {BOOKSHELF_DIR.casefold(), LEGACY_BOOKSHELF_DIR.casefold()}
                    and len(parts) - index == 3
                ),
                None,
            )
            if bookshelf_index is None:
                continue

            category_key = parts[bookshelf_index + 1].casefold()
            if category_key == LEGACY_UNCLASSIFIED_DIR.casefold():
                category_key = UNCLASSIFIED.casefold()
            category_name = categories.get(category_key)
            if not category_name:
                continue

            category_path = shelf_root / category_name
            candidate = category_path / parts[bookshelf_index + 2]
            if (candidate.is_symlink() or not candidate.is_file()
                    or candidate.suffix.lower() not in SUPPORTED_SUFFIXES):
                continue
            new_path = candidate.resolve(strict=True)
            new_path.relative_to(resolved_shelf_root)
            old_resolved = old_path.resolve(strict=False)
        except (OSError, RuntimeError, ValueError, IndexError):
            continue

        if old_resolved == new_path:
            continue
        # Treat the old path hash as a permanent ID. Notes may be temporarily
        # inaccessible, and old backups must still refer to this same book.
        record["path"] = str(new_path)
        record["stable_id"] = True
        changed = True

    return changed
