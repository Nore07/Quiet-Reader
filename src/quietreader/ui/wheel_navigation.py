"""Shared high-resolution wheel handling for reader page navigation."""

from PySide6.QtCore import QObject, Qt, QTimer


class WheelPageAccumulator(QObject):
    """Accumulate small steps, never queue extra turns from a fast scroll."""

    ANGLE_STEP = 120
    PIXEL_STEP = 60
    RESET_DELAY_MS = 180
    TURN_INTERVAL_MS = 300

    def __init__(self, turn_page, parent=None):
        super().__init__(parent)
        self._turn_page = turn_page
        self._delta = 0
        self._direction = 0
        self._source = ""
        self._reset_timer = QTimer(self)
        self._reset_timer.setSingleShot(True)
        self._reset_timer.setInterval(self.RESET_DELAY_MS)
        self._reset_timer.timeout.connect(self.reset)
        self._last_turn_direction = 0
        self._cooldown = QTimer(self)
        self._cooldown.setSingleShot(True)
        self._cooldown.setTimerType(Qt.TimerType.PreciseTimer)
        self._cooldown.setInterval(self.TURN_INTERVAL_MS)

    def reset(self):
        self._delta = 0
        self._direction = 0
        self._source = ""
        self._reset_timer.stop()

    def handle(self, event, *, pause_before_next=False):
        modifiers = event.modifiers()
        if event.phase() == Qt.ScrollPhase.ScrollMomentum or modifiers & (
            Qt.KeyboardModifier.ControlModifier
            | Qt.KeyboardModifier.AltModifier
            | Qt.KeyboardModifier.ShiftModifier
        ):
            self.reset()
            event.accept()
            return

        if event.phase() in (Qt.ScrollPhase.ScrollBegin, Qt.ScrollPhase.ScrollEnd):
            self.reset()

        angle_delta = event.angleDelta().y()
        pixel_delta = event.pixelDelta().y()
        if pixel_delta:
            delta = pixel_delta
            threshold = self.PIXEL_STEP
            source = "pixel"
        elif angle_delta:
            delta = angle_delta
            threshold = self.ANGLE_STEP
            source = "angle"
        else:
            event.ignore()
            return

        direction = 1 if delta > 0 else -1
        if direction == self._last_turn_direction and self._cooldown.isActive():
            # At an illustration warning, require a quiet interval before going forward.
            if pause_before_next and direction < 0:
                self._cooldown.start()
            self.reset()
            event.accept()
            return
        if self._source != source or (self._direction and self._direction != direction):
            self._delta = 0
        self._source = source
        self._direction = direction
        self._delta += delta

        if abs(self._delta) >= threshold:
            self.reset()
            self._last_turn_direction = direction
            self._cooldown.start()
            self._turn_page(-direction)
        else:
            self._reset_timer.start()
        event.accept()
