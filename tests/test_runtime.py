"""Offline smoke tests for the supported local reader formats."""
import os
from pathlib import Path
import tomllib

os.environ.setdefault("QT_QPA_PLATFORM", "offscreen")

import pytest
from PySide6.QtGui import QPainter, QPdfWriter
from PySide6.QtWidgets import QApplication

from quietreader.content import local


def test_runtime_requirements_match_metadata():
    root = Path(__file__).resolve().parents[1]
    metadata = tomllib.loads((root / "pyproject.toml").read_text(encoding="utf-8"))
    requirements = (root / "requirements.txt").read_text(encoding="utf-8").splitlines()
    assert sorted(metadata["project"]["dependencies"]) == sorted(
        requirement for requirement in requirements if requirement and not requirement.startswith("#")
    )
    assert any(line.startswith("PySide6-Pdf") for line in requirements)


def test_pdf_raster_page_and_missing_pdf_component(tmp_path, monkeypatch):
    app = QApplication.instance() or QApplication([])
    path = tmp_path / "drawing.pdf"
    writer = QPdfWriter(str(path))
    painter = QPainter(writer)
    painter.drawRect(100, 100, 500, 500)
    painter.end()
    del painter, writer
    book = local.load_book(path)
    assert app and book.sections[0].images
    monkeypatch.setattr(local, "QPdfDocument", None)
    with pytest.raises(local.ImportError, match="PySide6-Pdf"):
        local.load_book(path)
    text = tmp_path / "text.txt"
    text.write_text("第一章\n书页上的故事。", encoding="utf-8")
    assert local.load_book(text).sections
