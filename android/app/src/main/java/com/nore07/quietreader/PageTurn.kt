package com.nore07.quietreader

import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.runtime.*
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.math.abs

internal data class PageDrag(val direction: Int, val fraction: Float, val grip: Float, val rise: Float)

internal class PageTurn(private val scope: CoroutineScope, private val turn: (Int) -> Unit) {
    var drag by mutableStateOf<PageDrag?>(null)
        private set
    val direction by derivedStateOf { drag?.direction ?: 0 }
    private var release: Job? = null
    val settling get() = release?.isActive == true

    fun move(dx: Float, dy: Float, startY: Float, width: Int, height: Int) {
        if (settling || width <= 0 || height <= 0) return
        val sign = drag?.direction ?: if (dx < 0) 1 else -1
        drag = PageDrag(sign, (-sign * dx / width).coerceIn(0f, 1f),
            (startY / height).coerceIn(0f, 1f), dy)
    }

    fun finish(elapsedMs: Long, cancel: Boolean = false) {
        val from = drag ?: return
        if (settling) return
        val complete = !cancel && commitTurn(from.fraction, elapsedMs)
        val end = if (complete) 1f else 0f
        val distance = abs(end - from.fraction)
        release = scope.launch {
            if (distance > .001f) {
                animate(from.fraction, end, animationSpec = tween(100 + (145 * distance).toInt())) { fraction, _ ->
                    drag = from.copy(fraction = fraction)
                }
            }
            drag = null
            if (complete) turn(from.direction)
        }
    }

    fun dispose() {
        release?.cancel()
        drag = null
    }
}

@Composable
internal fun rememberPageTurn(key: Any, turn: (Int) -> Unit): PageTurn {
    val scope = rememberCoroutineScope()
    // A gesture always commits the neighbours of the page on which it began.
    val gesture = remember(key) { PageTurn(scope, turn) }
    DisposableEffect(gesture) { onDispose { gesture.dispose() } }
    return gesture
}
