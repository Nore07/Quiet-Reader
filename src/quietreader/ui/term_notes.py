"""In-book term matcher, hover preview card, and themed add/edit/import dialogs."""

from dataclasses import asdict, is_dataclass
from html import escape
import re

from PySide6.QtCore import QEvent, QPointF, QRect, QRectF, QSize, Qt
from PySide6.QtGui import QColor, QFont, QFontMetrics, QGuiApplication, QPainter, QPainterPath, QPen
from PySide6.QtWidgets import (
    QApplication, QComboBox, QDialog, QFrame, QHBoxLayout, QLabel, QLineEdit, QListWidget, QListWidgetItem,
    QPlainTextEdit, QPushButton, QRadioButton, QStyle, QStyledItemDelegate, QStyleOptionViewItem,
    QVBoxLayout, QWidget,
)

from quietreader.i18n import resolve_language, tr
from quietreader.persistence.store import (
    MAX_TERM_NOTE, MAX_TERM_TEXT, normalize_term_aliases, normalize_term_note, normalize_term_text, term_name_variants,
)
from quietreader.ui.theme import colors, stylesheet


def alias_from_selection(text: str) -> str:
    """Never truncate a selection or create a name the semicolon editor would split."""
    alias = " ".join(text.replace("\x00", "").split())
    return alias if len(alias) <= MAX_TERM_TEXT and ";" not in alias and "；" not in alias else ""


def compile_term_matcher(records) -> tuple[list[dict], re.Pattern | None, dict[str, dict]]:
    """Compile a single longest-first case-insensitive regex and casefold lookup table."""
    cleaned: list[dict] = []
    raw_aliases_by_record = []
    seen_primary: set[str] = set()
    for raw in (records or ()):
        item = asdict(raw) if is_dataclass(raw) else raw
        if not isinstance(item, dict):
            continue
        term = normalize_term_text(item.get("term", ""))
        note = normalize_term_note(item.get("note", ""))
        if not term or not note:
            continue
        key = term.casefold()
        if key in seen_primary:
            continue
        seen_primary.add(key)
        cleaned.append({
            "term": term,
            "note": note,
            "created": str(item.get("created", ""))[:40],
            "aliases": [],
        })
        raw_aliases_by_record.append(item.get("aliases", []))

    seen_aliases: set[str] = set()
    for record, raw_aliases in zip(cleaned, raw_aliases_by_record):
        aliases = []
        for alias in normalize_term_aliases(raw_aliases, primary=record["term"]):
            key = alias.casefold()
            if key in seen_primary or key in seen_aliases:
                continue
            seen_aliases.add(key)
            aliases.append(alias)
        record["aliases"] = aliases

    ordered = sorted(cleaned, key=lambda r: len(r["term"]), reverse=True)
    matches = [(record["term"], record) for record in ordered]
    matches.extend(
        (alias, record)
        for record in ordered
        for alias in record["aliases"]
    )
    matches.sort(key=lambda item: len(item[0]), reverse=True)
    lookup = {name.casefold(): record for name, record in matches}
    pattern = (
        re.compile("|".join(re.escape(name) for name, _record in matches), re.IGNORECASE)
        if ordered
        else None
    )
    return ordered, pattern, lookup


def find_term_spans(
    text: str,
    pattern: re.Pattern | None,
    lookup: dict[str, dict],
    *,
    excluded_mask: list[bool] | None = None,
) -> list[tuple[int, int, dict]]:
    """Find non-overlapping term spans in text, skipping masked characters (e.g. placeholders)."""
    if not text or pattern is None or not lookup:
        return []
    searchable = text
    if excluded_mask is not None and any(excluded_mask):
        searchable = "".join(
            "\x00" if (idx < len(excluded_mask) and excluded_mask[idx]) else ch
            for idx, ch in enumerate(text)
        )
    spans: list[tuple[int, int, dict]] = []
    for match in pattern.finditer(searchable):
        start = match.start()
        end = match.end()
        if end <= start:
            continue
        matched_text = match.group(0)
        record = lookup.get(matched_text.casefold()) or lookup.get(matched_text.lower())
        if record is not None:
            spans.append((start, end, record))
    return spans


class TermHoverCard(QWidget):
    """Non-activating, click-through preview card (in-surface or top-level floating)."""

    _MAX_WIDTH = 260
    _MIN_WIDTH = 140
    _PAD_X = 12
    _PAD_TOP = 10
    _PAD_BOTTOM = 11
    _SPACING = 5
    _GAP = 6
    _BORDER_PX = 1
    _TEXT_HEIGHT_BUFFER = 3

    def __init__(self, parent=None, *, floating: bool = False):
        super().__init__(parent)
        self._floating = bool(floating)
        self.setObjectName("termHoverCardHost")
        if self._floating:
            self.setWindowFlags(
                Qt.WindowType.ToolTip
                | Qt.WindowType.FramelessWindowHint
                | Qt.WindowType.WindowStaysOnTopHint
                | Qt.WindowType.WindowDoesNotAcceptFocus
            )
            self.setAttribute(Qt.WidgetAttribute.WA_TranslucentBackground, True)
        self.setAttribute(Qt.WidgetAttribute.WA_TransparentForMouseEvents, True)
        self.setAttribute(Qt.WidgetAttribute.WA_ShowWithoutActivating, True)
        self.setFocusPolicy(Qt.FocusPolicy.NoFocus)
        self._term = ""
        self._note = ""

        host_layout = QVBoxLayout(self)
        host_layout.setContentsMargins(0, 0, 0, 0)
        host_layout.setSpacing(0)

        self.card = QFrame(self)
        self.card.setObjectName("termHoverCard")
        self.card.setAttribute(Qt.WidgetAttribute.WA_StyledBackground, True)
        self.card.setAttribute(Qt.WidgetAttribute.WA_TransparentForMouseEvents, True)
        host_layout.addWidget(self.card)

        layout = QVBoxLayout(self.card)
        layout.setContentsMargins(self._PAD_X, self._PAD_TOP, self._PAD_X, self._PAD_BOTTOM)
        layout.setSpacing(self._SPACING)

        self.term_label = QLabel("", self.card)
        self.term_label.setObjectName("termHoverTitle")
        self.term_label.setTextFormat(Qt.TextFormat.PlainText)
        self.term_label.setWordWrap(True)
        self.term_label.setAlignment(Qt.AlignmentFlag.AlignLeft | Qt.AlignmentFlag.AlignTop)
        layout.addWidget(self.term_label)

        self.divider = QFrame(self.card)
        self.divider.setObjectName("termHoverDivider")
        self.divider.setFixedHeight(1)
        layout.addWidget(self.divider)

        self.note_label = QLabel("", self.card)
        self.note_label.setObjectName("termHoverBody")
        self.note_label.setTextFormat(Qt.TextFormat.PlainText)
        self.note_label.setWordWrap(True)
        self.note_label.setAlignment(Qt.AlignmentFlag.AlignLeft | Qt.AlignmentFlag.AlignTop)
        layout.addWidget(self.note_label)

        self.hide()

    @property
    def current_term(self) -> str:
        return self._term

    @property
    def current_note(self) -> str:
        return self._note

    @staticmethod
    def _measure_wrapped(metrics: QFontMetrics, text: str, width: int) -> QRect:
        return metrics.boundingRect(
            0, 0, max(40, width), 4000,
            Qt.AlignmentFlag.AlignLeft | Qt.AlignmentFlag.AlignTop | Qt.TextFlag.TextWordWrap,
            text,
        )

    @classmethod
    def _label_height_for(cls, label: QLabel, metrics: QFontMetrics, text: str, width: int) -> int:
        label.setText(text)
        hfw = label.heightForWidth(max(40, width))
        fm_h = cls._measure_wrapped(metrics, text, width).height()
        return max(metrics.height(), hfw, fm_h) + cls._TEXT_HEIGHT_BUFFER

    def _fit_note_to_height(self, metrics: QFontMetrics, note: str, width: int, max_height: int) -> tuple[str, int]:
        full_h = self._label_height_for(self.note_label, metrics, note, width)
        if full_h <= max_height:
            return note, full_h
        low, high = 1, len(note)
        best = "…"
        best_h = self._label_height_for(self.note_label, metrics, best, width)
        while low <= high:
            mid = (low + high) // 2
            candidate = note[:mid].rstrip() + "…"
            cand_h = self._label_height_for(self.note_label, metrics, candidate, width)
            if cand_h <= max_height:
                best = candidate
                best_h = cand_h
                low = mid + 1
            else:
                high = mid - 1
        return best, best_h

    def show_for(
        self,
        term: str,
        note: str,
        anchor_rect: QRect,
        bounds_rect: QRect | None = None,
        *,
        prefer_above: bool = False,
        matched_term: str | None = None,
    ):
        if self._floating:
            if bounds_rect is not None and bounds_rect.isValid():
                bounds = QRect(bounds_rect)
            else:
                screen = QGuiApplication.screenAt(anchor_rect.center()) or QGuiApplication.primaryScreen()
                bounds = screen.availableGeometry() if screen is not None else QRect(0, 0, 1280, 720)
        else:
            parent = self.parentWidget()
            if parent is None:
                return
            parent_rect = QRect(0, 0, max(120, parent.width()), max(80, parent.height()))
            if bounds_rect is None or not bounds_rect.isValid():
                bounds = parent_rect
            else:
                bounds = bounds_rect.intersected(parent_rect)
                if not bounds.isValid() or bounds.width() < 80 or bounds.height() < 60:
                    bounds = parent_rect

        clean_term = (term or "").strip()
        clean_note = (note or "").strip()
        if not clean_term or not clean_note:
            self.dismiss()
            return

        clean_match = (matched_term or "").strip()
        display_term = (
            f"{clean_match}（{clean_term}）"
            if clean_match and clean_match.casefold() != clean_term.casefold()
            else clean_term
        )

        self._term = clean_term
        self._note = clean_note
        self.term_label.setMinimumSize(0, 0)
        self.term_label.setMaximumSize(16777215, 16777215)
        self.note_label.setMinimumSize(0, 0)
        self.note_label.setMaximumSize(16777215, 16777215)
        self.ensurePolished()
        self.card.ensurePolished()
        self.term_label.ensurePolished()
        self.note_label.ensurePolished()

        bounds_w = bounds.width()
        bounds_h = bounds.height()
        margin = 6 if bounds_w < 420 or bounds_h < 220 else 10
        avail_left = bounds.left() + margin
        avail_top = bounds.top() + margin
        avail_right = bounds.right() - margin
        avail_bottom = bounds.bottom() - margin
        avail_w = max(80, avail_right - avail_left + 1)
        avail_h = max(56, avail_bottom - avail_top + 1)

        max_card_w = max(120, min(self._MAX_WIDTH, avail_w))
        max_inner_w = max(60, max_card_w - self._PAD_X * 2 - self._BORDER_PX * 2)

        term_metrics = QFontMetrics(self.term_label.font())
        note_metrics = QFontMetrics(self.note_label.font())
        term_natural = self._measure_wrapped(term_metrics, display_term, max_inner_w)
        note_natural = self._measure_wrapped(note_metrics, clean_note, max_inner_w)

        inner_w = min(
            max_inner_w,
            max(self._MIN_WIDTH - self._PAD_X * 2 - self._BORDER_PX * 2, max(term_natural.width(), note_natural.width()) + 6),
        )
        card_w = min(max_card_w, inner_w + self._PAD_X * 2 + self._BORDER_PX * 2)
        inner_w = max(60, card_w - self._PAD_X * 2 - self._BORDER_PX * 2)

        term_h = self._label_height_for(self.term_label, term_metrics, display_term, inner_w)
        min_note_h = note_metrics.height() + self._TEXT_HEIGHT_BUFFER
        chrome_h = self._PAD_TOP + self._PAD_BOTTOM + self._SPACING * 2 + 1 + self._BORDER_PX * 2

        space_below = (avail_bottom + 1) - (anchor_rect.bottom() + 1 + self._GAP)
        space_above = (anchor_rect.top() - self._GAP) - avail_top
        max_overall_h = max(56, min(260, avail_h))

        full_note_h = self._label_height_for(self.note_label, note_metrics, clean_note, inner_w)
        full_card_h = chrome_h + term_h + full_note_h

        if prefer_above:
            if full_card_h <= min(max_overall_h, space_above):
                place_below = False
                allowed_h = min(max_overall_h, space_above)
            elif full_card_h <= min(max_overall_h, space_below):
                place_below = True
                allowed_h = min(max_overall_h, space_below)
            elif max(space_above, space_below) >= chrome_h + term_h + min_note_h:
                place_below = space_below > space_above
                allowed_h = min(max_overall_h, max(space_above, space_below))
            else:
                place_below = space_below > space_above
                allowed_h = max_overall_h
        else:
            if full_card_h <= min(max_overall_h, space_below):
                place_below = True
                allowed_h = min(max_overall_h, space_below)
            elif full_card_h <= min(max_overall_h, space_above):
                place_below = False
                allowed_h = min(max_overall_h, space_above)
            elif max(space_below, space_above) >= chrome_h + term_h + min_note_h:
                place_below = space_below >= space_above
                allowed_h = min(max_overall_h, max(space_below, space_above))
            else:
                place_below = space_below >= space_above
                allowed_h = max_overall_h

        max_note_h = max(min_note_h, allowed_h - chrome_h - term_h)
        display_note, note_h = self._fit_note_to_height(note_metrics, clean_note, inner_w, max_note_h)
        card_h = min(max_overall_h, chrome_h + term_h + note_h)

        self.term_label.setText(display_term)
        self.term_label.setFixedWidth(inner_w)
        self.term_label.setFixedHeight(term_h)
        self.note_label.setText(display_note)
        self.note_label.setFixedWidth(inner_w)
        self.note_label.setFixedHeight(note_h)

        x = anchor_rect.left() - 4
        x = max(avail_left, min(x, avail_right - card_w + 1))
        if place_below:
            y = anchor_rect.bottom() + 1 + self._GAP
        else:
            y = anchor_rect.top() - self._GAP - card_h
        y = max(avail_top, min(y, avail_bottom - card_h + 1))

        self.setGeometry(x, y, card_w, card_h)
        self.show()
        self.raise_()

    def dismiss(self):
        self._term = ""
        self._note = ""
        if not self.isHidden():
            self.hide()


class TermNoteDialog(QDialog):
    """Themed modal dialog for adding or editing a book term annotation."""

    def __init__(
        self,
        *,
        theme: str = "system",
        language: str = "system",
        term: str = "",
        note: str = "",
        aliases: list[str] | None = None,
        reserved_names: set[str] | None = None,
        editing: bool = False,
        parent=None,
    ):
        super().__init__(parent)
        if parent is not None and parent.windowFlags() & Qt.WindowType.WindowStaysOnTopHint:
            self.setWindowFlag(Qt.WindowType.WindowStaysOnTopHint, True)
        self._language = language
        self._editing = bool(editing)
        self._initial_term = normalize_term_text(term)
        self._reserved_names = {
            normalize_term_text(name).casefold()
            for name in (reserved_names or set())
            if normalize_term_text(name)
        }
        self.delete_requested = False
        self._enforcing_limit = False

        self.setModal(True)
        self.setWindowTitle(tr("编辑词条标注" if self._editing else "添加词条标注", language))
        self.setStyleSheet(stylesheet(colors(theme)))
        self.setMinimumWidth(340)
        self.resize(400, 360)

        outer = QVBoxLayout(self)
        outer.setContentsMargins(16, 14, 16, 14)
        outer.setSpacing(10)

        term_head = QHBoxLayout()
        term_head.setContentsMargins(0, 0, 0, 0)
        self.term_label = QLabel(tr("词条名称", language), self)
        self.term_label.setObjectName("popoverLabel")
        self.term_counter = QLabel("", self)
        self.term_counter.setObjectName("status")
        term_head.addWidget(self.term_label)
        term_head.addStretch(1)
        term_head.addWidget(self.term_counter)
        outer.addLayout(term_head)

        self.term_input = QLineEdit(self)
        self.term_input.setMaxLength(MAX_TERM_TEXT)
        self.term_input.setPlaceholderText(tr("例如：韩立、墨居仁、七玄门…", language))
        self.term_input.setText(self._initial_term)
        if self._editing:
            self.term_input.setToolTip(tr("更改名称后，原名称会自动保留为别名。", language))
            self.term_counter.setToolTip(self.term_input.toolTip())
        self.term_input.textChanged.connect(self._sync_state)
        outer.addWidget(self.term_input)

        self.alias_label = QLabel(tr("别名（用 ; 分隔）", language), self)
        self.alias_label.setObjectName("popoverLabel")
        self.alias_input = QLineEdit(self)
        self.alias_input.setPlaceholderText(
            tr("例如：旧译名;别称;简称（；会自动转换为 ;）", language)
        )
        self.alias_input.setText(
            "; ".join(normalize_term_aliases(aliases or [], primary=self._initial_term))
        )
        self.alias_input.textChanged.connect(self._on_alias_text_changed)
        outer.addWidget(self.alias_label)
        outer.addWidget(self.alias_input)

        note_head = QHBoxLayout()
        note_head.setContentsMargins(0, 0, 0, 0)
        self.note_label = QLabel(tr("介绍或看法", language), self)
        self.note_label.setObjectName("popoverLabel")
        self.note_counter = QLabel("", self)
        self.note_counter.setObjectName("status")
        note_head.addWidget(self.note_label)
        note_head.addStretch(1)
        note_head.addWidget(self.note_counter)
        outer.addLayout(note_head)

        self.note_input = QPlainTextEdit(self)
        self.note_input.setPlaceholderText(tr("写下人物关系、地名背景或个人看法…", language))
        self.note_input.setPlainText(normalize_term_note(note))
        self.note_input.setTabChangesFocus(True)
        self.note_input.setMinimumHeight(112)
        self.note_input.textChanged.connect(self._on_note_changed)
        self.note_input.installEventFilter(self)
        outer.addWidget(self.note_input, 1)

        actions = QHBoxLayout()
        actions.setContentsMargins(0, 4, 0, 0)
        actions.setSpacing(8)
        self.delete_button = None
        if self._editing:
            self.delete_button = QPushButton(tr("删除", language), self)
            self.delete_button.setObjectName("dangerAction")
            self.delete_button.setFocusPolicy(Qt.FocusPolicy.NoFocus)
            self.delete_button.clicked.connect(self._request_delete)
            actions.addWidget(self.delete_button)
        actions.addStretch(1)
        self.cancel_button = QPushButton(tr("取消", language), self)
        self.cancel_button.clicked.connect(self.reject)
        actions.addWidget(self.cancel_button)
        self.save_button = QPushButton(tr("保存", language), self)
        self.save_button.setObjectName("primary")
        self.save_button.setDefault(True)
        self.save_button.clicked.connect(self.accept)
        actions.addWidget(self.save_button)
        outer.addLayout(actions)

        self._sync_state()
        if self._editing or self.term_input.text().strip():
            self.note_input.setFocus()
            cursor = self.note_input.textCursor()
            cursor.movePosition(cursor.MoveOperation.End)
            self.note_input.setTextCursor(cursor)
        else:
            self.term_input.setFocus()

    def _on_note_changed(self):
        if self._enforcing_limit:
            return
        text = self.note_input.toPlainText()
        if len(text) > MAX_TERM_NOTE:
            self._enforcing_limit = True
            try:
                cursor = self.note_input.textCursor()
                pos = min(cursor.position(), MAX_TERM_NOTE)
                self.note_input.setPlainText(text[:MAX_TERM_NOTE])
                cursor = self.note_input.textCursor()
                cursor.setPosition(pos)
                self.note_input.setTextCursor(cursor)
            finally:
                self._enforcing_limit = False
        self._sync_state()

    def _sync_state(self):
        clean_term = normalize_term_text(self.term_input.text())
        aliases = self._aliases_for_term(clean_term)
        raw_note = self.note_input.toPlainText()
        clean_note = normalize_term_note(raw_note)
        conflict = next(
            (
                name for name in [clean_term, *aliases]
                if name.casefold() in self._reserved_names
            ),
            "",
        )
        if conflict:
            self.term_counter.setText(tr("名称冲突", self._language))
            self.term_counter.setToolTip(
                tr("词条名称已被其他词条使用：{name}", self._language, name=conflict)
            )
        else:
            self.term_counter.setText(f"{len(clean_term)} / {MAX_TERM_TEXT}")
            self.term_counter.setToolTip(self.term_input.toolTip())
        self.note_counter.setText(f"{min(len(raw_note), MAX_TERM_NOTE)} / {MAX_TERM_NOTE}")
        self.save_button.setEnabled(bool(clean_term and clean_note and not conflict))

    def _aliases_for_term(self, clean_term: str) -> list[str]:
        aliases = normalize_term_aliases(
            self.alias_input.text(),
            primary=clean_term,
        )
        if self._editing and self._initial_term.casefold() != clean_term.casefold():
            aliases = normalize_term_aliases(
                [*aliases, self._initial_term],
                primary=clean_term,
            )
        return aliases

    def _on_alias_text_changed(self, text: str):
        normalized = text.replace("；", ";")
        if normalized != text:
            cursor = self.alias_input.cursorPosition()
            self.alias_input.blockSignals(True)
            self.alias_input.setText(normalized)
            self.alias_input.setCursorPosition(min(cursor, len(normalized)))
            self.alias_input.blockSignals(False)
        self._sync_state()

    def _request_delete(self):
        self.delete_requested = True
        self.accept()

    def values(self) -> tuple[str, str, list[str]]:
        term = normalize_term_text(self.term_input.text())
        return (
            term,
            normalize_term_note(self.note_input.toPlainText()),
            self._aliases_for_term(term),
        )

    def eventFilter(self, watched, event):
        if (
            watched is self.note_input
            and event.type() == QEvent.Type.KeyPress
            and event.key() in (Qt.Key.Key_Return, Qt.Key.Key_Enter)
            and (event.modifiers() & Qt.KeyboardModifier.ControlModifier)
        ):
            if self.save_button.isEnabled():
                self.accept()
            return True
        return super().eventFilter(watched, event)


class _ChevronComboBox(QComboBox):
    """QComboBox with a crisp vector downward chevron instead of a CSS border triangle."""

    def __init__(self, arrow_color: str, parent=None):
        super().__init__(parent)
        self._arrow_color = arrow_color

    def paintEvent(self, event):
        super().paintEvent(event)
        painter = QPainter(self)
        painter.setRenderHint(QPainter.RenderHint.Antialiasing, True)
        cx = self.width() - 15.0
        cy = self.height() / 2.0
        pen = QPen(QColor(self._arrow_color), 1.6, Qt.PenStyle.SolidLine)
        pen.setCapStyle(Qt.PenCapStyle.RoundCap)
        pen.setJoinStyle(Qt.PenJoinStyle.RoundJoin)
        painter.setPen(pen)
        path = QPainterPath()
        path.moveTo(cx - 3.5, cy - 1.8)
        path.lineTo(cx, cy + 2.0)
        path.lineTo(cx + 3.5, cy - 1.8)
        painter.drawPath(path)


class _TermListDelegate(QStyledItemDelegate):
    """Two-line term previews, with checkboxes only for multi-select imports."""

    def __init__(self, palette: dict, parent=None):
        super().__init__(parent)
        self._palette = dict(palette)

    def _paint_checkbox(self, painter, opt):
        c = self._palette
        widget = opt.widget
        style = widget.style() if widget is not None else None
        if style is not None:
            ind_rect = style.subElementRect(QStyle.SubElement.SE_ItemViewItemCheckIndicator, opt, widget)
            text_rect = style.subElementRect(QStyle.SubElement.SE_ItemViewItemText, opt, widget)
        else:
            ind_rect = QRect(opt.rect.left() + 8, opt.rect.top() + (opt.rect.height() - 16) // 2, 16, 16)
            text_rect = opt.rect.adjusted(32, 4, -8, -4)

        box_size = 15.0
        bx = ind_rect.center().x() - box_size / 2.0 + 0.5
        by = opt.rect.center().y() - box_size / 2.0 + 0.5
        box_rect = QRectF(bx, by, box_size, box_size)
        checked = opt.checkState == Qt.CheckState.Checked

        if checked:
            accent = QColor(c["accent"])
            painter.setPen(QPen(accent, 1.4))
            painter.setBrush(accent)
            painter.drawRoundedRect(box_rect, 4.0, 4.0)
            check_pen = QPen(QColor(c.get("on_accent", c["paper"])), 1.9, Qt.PenStyle.SolidLine)
            check_pen.setCapStyle(Qt.PenCapStyle.RoundCap)
            check_pen.setJoinStyle(Qt.PenJoinStyle.RoundJoin)
            painter.setPen(check_pen)
            painter.setBrush(Qt.BrushStyle.NoBrush)
            path = QPainterPath()
            path.moveTo(bx + 3.4, by + 7.8)
            path.lineTo(bx + 6.3, by + 10.7)
            path.lineTo(bx + 11.7, by + 4.7)
            painter.drawPath(path)
        else:
            painter.setPen(QPen(QColor(c.get("line_strong", c["line"])), 1.5))
            painter.setBrush(QColor(c.get("elevated", c["paper"])))
            painter.drawRoundedRect(box_rect, 4.0, 4.0)
        return max(text_rect.left(), int(bx + box_size + 10))

    def paint(self, painter: QPainter, option: QStyleOptionViewItem, index):
        opt = QStyleOptionViewItem(option)
        self.initStyleOption(opt, index)

        painter.save()
        painter.setRenderHint(QPainter.RenderHint.Antialiasing, True)
        painter.setRenderHint(QPainter.RenderHint.TextAntialiasing, True)

        c = self._palette
        row_rect = QRectF(opt.rect).adjusted(2.0, 1.0, -2.0, -1.0)
        if opt.state & QStyle.StateFlag.State_Selected:
            painter.setPen(Qt.PenStyle.NoPen)
            painter.setBrush(QColor(c["selected"]))
            painter.drawRoundedRect(row_rect, 6.0, 6.0)
        elif opt.state & QStyle.StateFlag.State_MouseOver:
            painter.setPen(Qt.PenStyle.NoPen)
            painter.setBrush(QColor(c.get("accent_hover", c["button"])))
            painter.drawRoundedRect(row_rect, 6.0, 6.0)

        checkable = bool(opt.features & QStyleOptionViewItem.ViewItemFeature.HasCheckIndicator)
        left_x = self._paint_checkbox(painter, opt) if checkable else opt.rect.left() + 10
        term = index.data(Qt.ItemDataRole.UserRole) or ""
        note_flat = index.data(Qt.ItemDataRole.UserRole + 2) or ""
        exists_tag = index.data(Qt.ItemDataRole.UserRole + 3) or ""

        right_x = opt.rect.right() - 10
        avail_w = max(40, right_x - left_x)

        title_font = QFont(opt.font)
        title_font.setWeight(QFont.Weight.DemiBold)
        title_metrics = QFontMetrics(title_font)

        body_font = QFont(opt.font)
        if body_font.pixelSize() > 0:
            body_font.setPixelSize(max(11, body_font.pixelSize() - 1))
        elif body_font.pointSizeF() > 0:
            body_font.setPointSizeF(max(8.5, body_font.pointSizeF() - 0.5))
        body_metrics = QFontMetrics(body_font)

        line_gap = 2
        total_h = title_metrics.height() + (line_gap + body_metrics.height() if note_flat else 0)
        top_y = opt.rect.top() + max(4, (opt.rect.height() - total_h) // 2)

        tag_w = 0
        if exists_tag and not checkable:
            remaining = max(0, avail_w - title_metrics.horizontalAdvance(term) - 12)
            exists_tag = body_metrics.elidedText(exists_tag, Qt.TextElideMode.ElideRight, remaining)
        if exists_tag:
            tag_w = body_metrics.horizontalAdvance(exists_tag) + 10
        term_elided = title_metrics.elidedText(term, Qt.TextElideMode.ElideRight, max(24, avail_w - tag_w))
        painter.setFont(title_font)
        painter.setPen(QColor(c["ink"]))
        painter.drawText(
            QRect(left_x, top_y, max(24, avail_w - tag_w), title_metrics.height()),
            Qt.AlignmentFlag.AlignLeft | Qt.AlignmentFlag.AlignVCenter,
            term_elided,
        )
        if exists_tag:
            term_w = title_metrics.horizontalAdvance(term_elided)
            tag_x = min(right_x - tag_w + 6, left_x + term_w + 8)
            painter.setFont(body_font)
            painter.setPen(QColor(c["accent"]))
            painter.drawText(
                QRect(tag_x, top_y, max(16, right_x - tag_x), title_metrics.height()),
                Qt.AlignmentFlag.AlignLeft | Qt.AlignmentFlag.AlignVCenter,
                exists_tag,
            )

        if note_flat:
            body_elided = body_metrics.elidedText(note_flat, Qt.TextElideMode.ElideRight, avail_w)
            painter.setFont(body_font)
            painter.setPen(QColor(c.get("ink_secondary", c["muted"])))
            painter.drawText(
                QRect(left_x, top_y + title_metrics.height() + line_gap, avail_w, body_metrics.height()),
                Qt.AlignmentFlag.AlignLeft | Qt.AlignmentFlag.AlignVCenter,
                body_elided,
            )
        painter.restore()

    def sizeHint(self, option: QStyleOptionViewItem, index) -> QSize:
        metrics = QFontMetrics(option.font)
        note_flat = index.data(Qt.ItemDataRole.UserRole + 2) or ""
        h = metrics.height() * (2 if note_flat else 1) + (18 if note_flat else 14)
        return QSize(max(120, option.rect.width()), max(44 if note_flat else 32, h))


class TermAliasDialog(QDialog):
    """Pick one term for the selected text without opening the full editor."""

    def __init__(self, *, alias: str, records: list[dict], theme="system", language="system", parent=None):
        super().__init__(parent)
        palette = colors(theme)
        self.setStyleSheet(stylesheet(palette))
        self.setModal(True)
        self.setWindowTitle(tr("添加别名", language))
        self.setMinimumWidth(300)
        self.resize(min(400, parent.width() - 28) if parent else 400, 338)
        outer = QVBoxLayout(self)
        outer.setContentsMargins(14, 12, 14, 12)
        outer.setSpacing(9)

        prompt = QLabel(self)
        prompt.setTextFormat(Qt.TextFormat.PlainText)
        prompt.setObjectName("settingsRowTitle")
        prompt.setWordWrap(True)
        prompt.ensurePolished()
        question = "“{alias}”是哪个词条的别名？"
        metrics = prompt.fontMetrics()
        available = self.minimumWidth() - 30 - metrics.horizontalAdvance(tr(question, language, alias=""))
        short = metrics.elidedText(alias, Qt.TextElideMode.ElideMiddle, max(90, available))
        prompt.setText(tr(question, language, alias=short))
        if short != alias:
            prompt.setAccessibleName(tr(question, language, alias=alias))
            prompt.setToolTip("<p>" + escape(alias) + "</p>")
        outer.addWidget(prompt)
        self.filter_input = QLineEdit(self)
        self.filter_input.setPlaceholderText(tr("搜索词条、别名或说明", language))
        self.filter_input.setAccessibleName(self.filter_input.placeholderText())
        self.filter_input.setClearButtonEnabled(True)
        self.filter_input.installEventFilter(self)
        outer.addWidget(self.filter_input)

        self.term_list = QListWidget(self)
        self.term_list.setObjectName("importTermList")
        self.term_list.setAccessibleName(tr("词条", language))
        self.term_list.setHorizontalScrollBarPolicy(Qt.ScrollBarPolicy.ScrollBarAlwaysOff)
        self.term_list.setItemDelegate(_TermListDelegate(palette, self.term_list))
        self.term_list.setMouseTracking(True)
        self._name_separator = "、" if resolve_language(language) == "zh_CN" else ", "
        self._choices = []
        for record in records:
            names = term_name_variants(record)
            note = record.get("note", "")
            if not names or not note.strip():
                continue
            self._choices.append((record, names, [name.casefold() for name in names], note.casefold()))
        outer.addWidget(self.term_list, 1)
        self.empty_label = QLabel(tr("没有匹配的词条", language), self)
        self.empty_label.setObjectName("status")
        self.empty_label.setAlignment(Qt.AlignmentFlag.AlignCenter)
        outer.addWidget(self.empty_label, 1)

        actions = QHBoxLayout()
        actions.addStretch()
        cancel = QPushButton(tr("取消", language), self)
        cancel.setAutoDefault(False)
        cancel.clicked.connect(self.reject)
        actions.addWidget(cancel)
        self.add_button = QPushButton(tr("添加别名", language), self)
        self.add_button.setObjectName("primary")
        self.add_button.setDefault(True)
        self.add_button.clicked.connect(self.accept)
        actions.addWidget(self.add_button)
        outer.addLayout(actions)

        self.filter_input.textChanged.connect(self._apply_filter)
        self.term_list.itemActivated.connect(self.accept)
        self._apply_filter()
        self.filter_input.setFocus()

    def _apply_filter(self, text=""):
        query = text.strip().casefold()
        # A person's name should come before other notes that mention them.
        exact, partial, mentions = [], [], []
        for record, names, keys, note in self._choices:
            if not query or query in keys:
                exact.append((record, names))
            elif any(query in key for key in keys):
                partial.append((record, names))
            elif query in note:
                mentions.append((record, names))

        self.term_list.clear()
        for record, names in exact + partial + mentions:
            item = QListWidgetItem(names[0], self.term_list)
            item.setData(Qt.ItemDataRole.UserRole, record["term"])
            item.setData(Qt.ItemDataRole.UserRole + 2, " ".join(record["note"].split()))
            item.setData(Qt.ItemDataRole.UserRole + 3, self._name_separator.join(names[1:]))
            item.setToolTip("<p>" + "<br>".join(escape(s) for s in [*names, record["note"]]) + "</p>")
        found = self.term_list.count() > 0
        self.term_list.setVisible(found)
        self.empty_label.setVisible(not found)
        self.add_button.setEnabled(found)
        if found:
            self.term_list.setCurrentRow(0)
            self.term_list.scrollToTop()

    def eventFilter(self, watched, event):
        if (watched is self.filter_input and event.type() == QEvent.Type.KeyPress
                and event.key() in (Qt.Key.Key_Up, Qt.Key.Key_Down)):
            QApplication.sendEvent(self.term_list, event)
            return True
        return super().eventFilter(watched, event)

    def selected_term(self) -> str:
        item = self.term_list.currentItem()
        return item.data(Qt.ItemDataRole.UserRole) if item else ""

    def accept(self):
        if self.selected_term():
            super().accept()


class ImportTermNotesDialog(QDialog):
    """Themed modal dialog for inheriting selected term notes from another book."""

    def __init__(
        self,
        *,
        sources: list[dict],
        existing_terms: set[str],
        theme: str = "system",
        language: str = "system",
        parent=None,
    ):
        super().__init__(parent)
        self._language = language
        self._sources = list(sources or [])
        self._existing_terms = {t.casefold() for t in (existing_terms or set())}
        self._palette = colors(theme)

        self.setModal(True)
        self.setWindowTitle(tr("从其他书继承词条", language))
        self.setStyleSheet(stylesheet(self._palette))
        self.setMinimumWidth(420)
        self.resize(470, 490)

        outer = QVBoxLayout(self)
        outer.setContentsMargins(16, 14, 16, 14)
        outer.setSpacing(10)

        source_label = QLabel(tr("来源书籍", language), self)
        source_label.setObjectName("popoverLabel")
        outer.addWidget(source_label)

        self.source_combo = _ChevronComboBox(self._palette["muted"], self)
        self.source_combo.setObjectName("importSourceCombo")
        for src in self._sources:
            count = len(src.get("records") or [])
            title = src.get("title") or src.get("id") or ""
            label = tr("《{title}》 · {count} 条", language, title=title, count=count)
            self.source_combo.addItem(label, src.get("id", ""))
        self.source_combo.currentIndexChanged.connect(self._populate_terms)
        outer.addWidget(self.source_combo)

        filter_row = QHBoxLayout()
        filter_row.setContentsMargins(0, 0, 0, 0)
        filter_row.setSpacing(6)
        self.filter_input = QLineEdit(self)
        self.filter_input.setObjectName("shelfSearch")
        self.filter_input.setClearButtonEnabled(True)
        self.filter_input.setPlaceholderText(tr("筛选词条…", language))
        self.filter_input.textChanged.connect(self._apply_filter)
        filter_row.addWidget(self.filter_input, 1)

        self.select_all_button = QPushButton(tr("全选", language), self)
        self.select_all_button.setObjectName("bookmarkAction")
        self.select_all_button.clicked.connect(lambda: self._set_visible_checked(True))
        filter_row.addWidget(self.select_all_button)

        self.select_none_button = QPushButton(tr("全不选", language), self)
        self.select_none_button.setObjectName("bookmarkAction")
        self.select_none_button.clicked.connect(lambda: self._set_visible_checked(False))
        filter_row.addWidget(self.select_none_button)
        outer.addLayout(filter_row)

        self.count_label = QLabel("", self)
        self.count_label.setObjectName("status")
        outer.addWidget(self.count_label)

        self.term_list = QListWidget(self)
        self.term_list.setObjectName("importTermList")
        self.term_list.setHorizontalScrollBarPolicy(Qt.ScrollBarPolicy.ScrollBarAlwaysOff)
        self.term_list.setTextElideMode(Qt.TextElideMode.ElideRight)
        self.term_list.setItemDelegate(_TermListDelegate(self._palette, self.term_list))
        self.term_list.itemChanged.connect(self._sync_counts)
        outer.addWidget(self.term_list, 1)

        strategy_label = QLabel(tr("名称或别名重复时", language), self)
        strategy_label.setObjectName("popoverLabel")
        outer.addWidget(strategy_label)

        self.skip_radio = QRadioButton(tr("跳过已有词条（保留当前说明）", language), self)
        self.skip_radio.setChecked(True)
        self.overwrite_radio = QRadioButton(tr("覆盖已有词条（使用来源说明）", language), self)
        outer.addWidget(self.skip_radio)
        outer.addWidget(self.overwrite_radio)

        actions = QHBoxLayout()
        actions.setContentsMargins(0, 6, 0, 0)
        actions.setSpacing(8)
        actions.addStretch(1)
        self.cancel_button = QPushButton(tr("取消", language), self)
        self.cancel_button.clicked.connect(self.reject)
        actions.addWidget(self.cancel_button)
        self.import_button = QPushButton(tr("继承所选词条", language), self)
        self.import_button.setObjectName("primary")
        self.import_button.setDefault(True)
        self.import_button.clicked.connect(self.accept)
        actions.addWidget(self.import_button)
        outer.addLayout(actions)

        self._populate_terms()

    def _current_source(self) -> dict | None:
        idx = self.source_combo.currentIndex()
        if 0 <= idx < len(self._sources):
            return self._sources[idx]
        return None

    def _populate_terms(self, *_args):
        self.term_list.blockSignals(True)
        self.term_list.clear()
        src = self._current_source()
        records = (src.get("records") or []) if src else []
        exists_tag = tr("[已有]", self._language)
        self.term_list.ensurePolished()
        metrics = QFontMetrics(self.term_list.font())
        avail_w = max(240, self.width() - 88)
        for record in records:
            term = record.get("term", "")
            note = record.get("note", "")
            if not term or not note:
                continue
            aliases = normalize_term_aliases(record.get("aliases", []), primary=term)
            note_flat = " ".join(note.split())
            names = [term, *aliases]
            already_exists = any(name.casefold() in self._existing_terms for name in names)
            header = f"{term}  {exists_tag}" if already_exists else term
            header_elided = metrics.elidedText(header, Qt.TextElideMode.ElideRight, avail_w)
            preview = metrics.elidedText(note_flat, Qt.TextElideMode.ElideRight, avail_w)
            item = QListWidgetItem(f"{header_elided}\n{preview}" if preview else header_elided)
            item.setFlags(
                Qt.ItemFlag.ItemIsEnabled
                | Qt.ItemFlag.ItemIsSelectable
                | Qt.ItemFlag.ItemIsUserCheckable
            )
            item.setCheckState(Qt.CheckState.Checked)
            item.setData(Qt.ItemDataRole.UserRole, term)
            item.setData(Qt.ItemDataRole.UserRole + 1, "\n".join([*names, note]).casefold())
            item.setData(Qt.ItemDataRole.UserRole + 2, note_flat)
            item.setData(Qt.ItemDataRole.UserRole + 3, exists_tag if already_exists else "")
            alias_tip = (
                tr("别名：{aliases}", self._language, aliases="、".join(aliases))
                if aliases else ""
            )
            item.setToolTip("\n".join(part for part in (term, alias_tip, note) if part))
            self.term_list.addItem(item)
        self.term_list.blockSignals(False)
        self._apply_filter()
        self._sync_counts()

    def _apply_filter(self, _text=""):
        query = self.filter_input.text().strip().casefold()
        for row in range(self.term_list.count()):
            item = self.term_list.item(row)
            haystack = item.data(Qt.ItemDataRole.UserRole + 1) or ""
            item.setHidden(bool(query) and query not in haystack)

    def _set_visible_checked(self, checked: bool):
        state = Qt.CheckState.Checked if checked else Qt.CheckState.Unchecked
        self.term_list.blockSignals(True)
        for row in range(self.term_list.count()):
            item = self.term_list.item(row)
            if not item.isHidden():
                item.setCheckState(state)
        self.term_list.blockSignals(False)
        self._sync_counts()

    def _sync_counts(self, *_args):
        total = self.term_list.count()
        selected = sum(
            1
            for row in range(total)
            if self.term_list.item(row).checkState() == Qt.CheckState.Checked
        )
        self.count_label.setText(
            tr("已选 {selected} / {total} 条", self._language, selected=selected, total=total)
        )
        self.import_button.setEnabled(selected > 0)

    def selection(self) -> tuple[str, list[str], bool]:
        source_id = self.source_combo.currentData() or ""
        terms = [
            self.term_list.item(row).data(Qt.ItemDataRole.UserRole)
            for row in range(self.term_list.count())
            if self.term_list.item(row).checkState() == Qt.CheckState.Checked
        ]
        return source_id, [t for t in terms if t], self.overwrite_radio.isChecked()
