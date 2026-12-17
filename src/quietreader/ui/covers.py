"""HiDPI book cover renderer: scales embedded EPUB covers or generates typographic covers."""

from functools import lru_cache
import hashlib

from PySide6.QtCore import QRectF, Qt
from PySide6.QtGui import (
    QColor, QFont, QFontMetrics, QLinearGradient, QPainter, QPainterPath, QPen,
    QPixmap, QPixmapCache, QTextLayout, QTextOption,
)

_COVER_THEMES = (
    ("#395246", "#23362d", "#eff1e8", "#a9c7ad"),  # deep pine
    ("#2f3e4d", "#1b2530", "#ece9df", "#b8cde0"),  # slate night
    ("#584c3d", "#3a3126", "#f2eadc", "#dec8a4"),  # warm walnut
    ("#46585c", "#2a383c", "#eef2f1", "#b4ccd1"),  # river mist
    ("#4d4452", "#302a35", "#eeeaf2", "#cfc0db"),  # plum ink
    ("#5d483f", "#3e2f28", "#f4ebe2", "#e2bfa8"),  # clay paper
)


def _cover_palette(seed: str):
    digest = hashlib.sha1((seed or "book").encode("utf-8")).digest()
    return _COVER_THEMES[digest[0] % len(_COVER_THEMES)]


def _rounded_clip(painter: QPainter, width: float, height: float, radius: float):
    path = QPainterPath()
    path.addRoundedRect(QRectF(0.0, 0.0, width, height), radius, radius)
    painter.setClipPath(path)


def render_cover_pixmap(
    title: str,
    author: str = "",
    fmt: str = "",
    cover_bytes: bytes = b"",
    width: int = 148,
    height: int = 196,
    radius: float = 8.0,
    scale: float = 2.0,
    mini: bool = False,
) -> QPixmap:
    """Render a crisp HiDPI rounded cover pixmap from EPUB image bytes or typographic fallback."""
    scale = float(scale)
    if cover_bytes:
        digest = hashlib.sha256(cover_bytes).hexdigest()
        cache_key = f"quietreader:cover:{digest}:{width}:{height}:{radius}:{scale}"
        cached = QPixmapCache.find(cache_key)
        if cached is not None:
            return cached
        raw = QPixmap()
        if raw.loadFromData(cover_bytes) and not raw.isNull():
            pw, ph = round(width * scale), round(height * scale)
            out = QPixmap(pw, ph)
            out.fill(Qt.GlobalColor.transparent)
            out.setDevicePixelRatio(scale)
            painter = QPainter(out)
            painter.setRenderHint(QPainter.RenderHint.Antialiasing, True)
            painter.setRenderHint(QPainter.RenderHint.SmoothPixmapTransform, True)
            _rounded_clip(painter, float(width), float(height), radius)
            scaled = raw.scaled(
                pw, ph,
                Qt.AspectRatioMode.KeepAspectRatioByExpanding,
                Qt.TransformationMode.SmoothTransformation,
            )
            sx = max(0, (scaled.width() - pw) // 2)
            sy = max(0, (scaled.height() - ph) // 2)
            painter.drawPixmap(QRectF(0, 0, width, height), scaled, QRectF(sx, sy, pw, ph))
            # Subtle spine shading + hairline inner border
            spine = QLinearGradient(0, 0, 7, 0)
            spine.setColorAt(0.0, QColor(0, 0, 0, 56))
            spine.setColorAt(1.0, QColor(0, 0, 0, 0))
            painter.fillRect(QRectF(0, 0, 7, height), spine)
            painter.setPen(QPen(QColor(255, 255, 255, 28), 1.0))
            painter.setBrush(Qt.BrushStyle.NoBrush)
            painter.drawRoundedRect(QRectF(0.5, 0.5, width - 1.0, height - 1.0), radius, radius)
            painter.end()
            QPixmapCache.insert(cache_key, out)
            return out
    return _cached_typographic_cover(title or "Untitled", author or "", fmt or "", width, height, radius, scale, mini)


def _cover_title_lines(title: str, font: QFont, width: int) -> list[str]:
    """Wrap two complete lines, then elide the remaining text on the third."""
    text = " ".join(title.split())
    layout = QTextLayout(text, font)
    option = QTextOption()
    option.setWrapMode(QTextOption.WrapMode.WrapAtWordBoundaryOrAnywhere)
    layout.setTextOption(option)
    # QTextLine's character offsets are UTF-16 code units.
    encoded = text.encode("utf-16-le")
    lines = []
    layout.beginLayout()
    for _ in range(3):
        line = layout.createLine()
        if not line.isValid():
            break
        line.setLineWidth(width)
        start = 2 * line.textStart()
        if len(lines) == 2:
            rest = encoded[start:].decode("utf-16-le")
            lines.append(QFontMetrics(font).elidedText(rest, Qt.TextElideMode.ElideRight, width))
        else:
            end = start + 2 * line.textLength()
            lines.append(encoded[start:end].decode("utf-16-le").strip())
    layout.endLayout()
    return lines


@lru_cache(maxsize=256)
def _cached_typographic_cover(
    title: str,
    author: str,
    fmt: str,
    width: int,
    height: int,
    radius: float,
    scale: float,
    mini: bool,
) -> QPixmap:
    pw, ph = round(width * scale), round(height * scale)
    pixmap = QPixmap(pw, ph)
    pixmap.fill(Qt.GlobalColor.transparent)
    pixmap.setDevicePixelRatio(scale)

    top_hex, bot_hex, fg_hex, accent_hex = _cover_palette(title)
    painter = QPainter(pixmap)
    painter.setRenderHint(QPainter.RenderHint.Antialiasing, True)
    _rounded_clip(painter, float(width), float(height), radius)

    grad = QLinearGradient(0, 0, width * 0.35, height)
    grad.setColorAt(0.0, QColor(top_hex))
    grad.setColorAt(1.0, QColor(bot_hex))
    painter.fillRect(QRectF(0, 0, width, height), grad)

    # Subtle book spine shadow
    spine = QLinearGradient(0, 0, 7, 0)
    spine.setColorAt(0.0, QColor(0, 0, 0, 62))
    spine.setColorAt(0.65, QColor(255, 255, 255, 16))
    spine.setColorAt(1.0, QColor(0, 0, 0, 0))
    painter.fillRect(QRectF(0, 0, 7, height), spine)

    accent_color = QColor(accent_hex)
    fg_color = QColor(fg_hex)

    if mini:
        # Clean minimalist botanical ridge silhouette for small 38x50 sidebar cover
        accent_soft = QColor(accent_hex)
        accent_soft.setAlpha(72)
        painter.setPen(Qt.PenStyle.NoPen)
        painter.setBrush(accent_soft)
        painter.drawEllipse(QRectF(width * 0.56, height * 0.16, width * 0.24, width * 0.24))
        hill = QPainterPath()
        hill.moveTo(0, height * 0.68)
        hill.quadTo(width * 0.38, height * 0.50, width, height * 0.64)
        hill.lineTo(width, height)
        hill.lineTo(0, height)
        hill.closeSubpath()
        hill_color = QColor(0, 0, 0, 58)
        painter.setBrush(hill_color)
        painter.drawPath(hill)
    else:
        if fmt:
            badge_font = QFont("Segoe UI")
            badge_font.setPixelSize(11)
            badge_font.setWeight(QFont.Weight.DemiBold)
            painter.setFont(badge_font)
            painter.setPen(fg_color)
            painter.drawText(
                QRectF(12, 11, width - 25, 18),
                Qt.AlignmentFlag.AlignRight | Qt.AlignmentFlag.AlignVCenter, fmt.upper()[:4],
            )

        usable = width - 29
        author = author.strip()
        title_font = QFont("Microsoft YaHei UI")
        title_font.setWeight(QFont.Weight.DemiBold)
        for px in (17, 16, 15, 14):
            title_font.setPixelSize(px)
            lines = _cover_title_lines(title, title_font, usable)
            if len(lines) < 2 or (len(lines[-1]) > 1 and not lines[-1].endswith("…")):
                break
        painter.setFont(title_font)
        pitch = painter.fontMetrics().height() + 3
        top = height - 18 - (20 if author else 0) - len(lines) * pitch
        painter.fillRect(QRectF(15, top - 13, 18, 1.5), accent_color)
        painter.setPen(fg_color)
        align = Qt.AlignmentFlag.AlignLeft | Qt.AlignmentFlag.AlignVCenter
        for line in lines:
            painter.drawText(QRectF(15, top, usable, pitch), align, line)
            top += pitch
        if author:
            sub_font = QFont("Microsoft YaHei UI")
            sub_font.setPixelSize(11)
            painter.setFont(sub_font)
            painter.setPen(accent_color)
            painter.drawText(
                QRectF(15, height - 33, usable, 17), align,
                painter.fontMetrics().elidedText(author, Qt.TextElideMode.ElideRight, usable),
            )

    painter.setPen(QPen(QColor(255, 255, 255, 28), 1.0))
    painter.setBrush(Qt.BrushStyle.NoBrush)
    painter.drawRoundedRect(QRectF(0.5, 0.5, width - 1.0, height - 1.0), radius, radius)
    painter.end()
    return pixmap
