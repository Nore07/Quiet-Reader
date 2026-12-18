package com.nore07.quietreader

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.input.pointer.changedToUp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.Dispatchers

@Composable
internal fun pageMarks(model: ReaderModel, loaded: Loaded): List<Bookmark> {
    if (!model.immersion.corners) return emptyList()
    val flow = remember(loaded.book.id) { model.bookmarks(loaded.book.id) }
    return flow.collectAsStateWithLifecycle(initialValue = emptyList(), context = Dispatchers.Main.immediate).value
}

internal fun List<Bookmark>.onSheet(start: Position, end: Int = start.offset + 1) =
    firstOrNull { it.chapter == start.chapter && it.offset in start.offset until end }

// The corner is painted inside each leaf, including the neighbouring leaf during a turn.
@Composable
internal fun PageCorner(model: ReaderModel, mark: Bookmark?, interactive: Boolean) {
    if (!model.immersion.corners) return
    val colors = MaterialTheme.colorScheme
    val folded = mark != null
    // A completed page turn must not animate the old page's fold onto the new one.
    val amount by key(model.position) {
        animateFloatAsState(if (folded) 1f else 0f, label = "paper corner")
    }
    var pull by remember { mutableFloatStateOf(0f) }
    fun activate() {
        if (model.menu) model.menu = false
        else if (mark != null) model.editMark(mark)
        else model.foldCorner(model.position)
    }
    val input = if (!interactive) Modifier else Modifier.semantics {
        role = Role.Button
        contentDescription = if (folded) "编辑折角书签" else "折角书签"
        onClick { activate(); true }
    }.pointerInput(mark, model.position) {
        val threshold = 28.dp.toPx()
        awaitEachGesture {
            val down = awaitFirstDown()
            down.consume()
            var moved = false
            try {
                while (true) {
                    val event = awaitPointerEvent()
                    val point = event.changes.singleOrNull() ?: break
                    if (point.isConsumed || point.id != down.id) break
                    val delta = point.position - down.position
                    moved = moved || delta.getDistance() > viewConfiguration.touchSlop
                    pull = (delta.y / threshold).coerceIn(0f, 1f)
                    if (point.changedToUp()) {
                        point.consume()
                        if (!moved || pull >= 1f) activate()
                        break
                    }
                    point.consume()
                }
            } finally { pull = 0f }
        }
    }
    val top = WindowInsets.safeDrawing.getTop(LocalDensity.current).toFloat()
    Box(Modifier.windowInsetsPadding(WindowInsets.safeDrawing)) {
        Canvas(Modifier.size(44.dp).then(input)) {
            val t = maxOf(amount, pull)
            // Extend to the physical top edge, but keep the touch target below the system bar.
            val w = (8f + t * 19f).dp.toPx()
            val h = top + (11f + t * 21f).dp.toPx()
            val tip = Offset(h, w) * (2f * w * h / (w * w + h * h))
            val shade = lerp(colors.background, colors.primary, .14f + t * .45f)
            translate(top = -top) {
                val cut = Path().apply { lineTo(w, 0f); lineTo(0f, h); close() }
                drawPath(cut, lerp(colors.background, colors.onBackground, .08f + .12f * t))
                // Reflect the original corner across the crease, then curl its free edges.
                fun flap(extra: Float) = Path().apply {
                    moveTo(w, 0f)
                    quadraticTo(tip.x * .76f + extra, tip.y * .62f, tip.x + extra, tip.y + extra)
                    quadraticTo(tip.x * .37f + extra, h * .66f + extra, 0f, h)
                    close()
                }
                drawPath(flap(3.dp.toPx()), Color.Black.copy(alpha = .06f))
                drawPath(flap(1.4.dp.toPx()), Color.Black.copy(alpha = .10f))
                drawPath(flap(0f), Brush.linearGradient(listOf(shade, colors.background, shade), tip * .45f, tip))
                drawLine(colors.onSurfaceVariant.copy(alpha = .32f), Offset(w, 0f), Offset(0f, h), .6.dp.toPx())
            }
        }
    }
}
