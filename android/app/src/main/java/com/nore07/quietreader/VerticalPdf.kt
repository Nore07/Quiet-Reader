package com.nore07.quietreader

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

// Preserve unusual aspect ratios with letterboxing instead of allocating unbounded-height views.
internal fun pdfHeight(viewport: IntSize, ratio: Float): Int =
    (viewport.width / ratio).roundToInt().coerceIn((viewport.height / 6).coerceAtLeast(1), viewport.height * 3)

@Composable
internal fun VerticalPdf(
    model: ReaderModel, loaded: Loaded, viewport: IntSize, zoom: MutableState<PdfView>, turn: (Int) -> Unit
) {
    val state = remember(viewport) { LazyListState(model.position.chapter) }
    val count = loaded.doc.chapters.size
    val go by rememberUpdatedState(turn)
    var view by zoom
    ReadingScrollEffect(state, model) { seek ->
        state.scrollToItem(model.position.chapter)
        state.trackReading(model, loaded, seek) { first, _, end ->
            // Select the page occupying most of the viewport, including the last short page.
            val main = state.layoutInfo.visibleItemsInfo.maxByOrNull { item ->
                minOf(item.offset + item.size, viewport.height) - maxOf(item.offset, 0)
            }?.index ?: first
            Position(if (end) count - 1 else main)
        }
    }

    LazyColumn(Modifier.fillMaxSize().testTag("verticalPdf")
        .pointerInput(state) {
            detectTapGestures { point ->
                when {
                    model.menu -> model.menu = false
                    view.zoom > 1f -> model.menu = true
                    point.x < size.width * .3f -> go(-1)
                    point.x > size.width * .7f -> go(1)
                    else -> model.menu = true
                }
            }
        }
        .pointerInput(state) {
            awaitEachGesture {
                awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                var scaling = false
                do {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    if (event.changes.size > 1) scaling = true
                    if ((scaling || view.zoom > 1f) && event.changes.any { it.pressed && it.previousPressed }) {
                        val focus = event.calculateCentroid(useCurrent = false)
                        val pan = event.calculatePan()
                        val next = (view.zoom * event.calculateZoom()).coerceIn(1f, 5f)
                        val scale = next / view.zoom
                        val edge = viewport.width * (next - 1) / 2
                        val x = focus.x - viewport.width / 2f
                        val dx = (view.pan.x - x) * scale + x + pan.x
                        view = PdfView(next, Offset(dx.coerceIn(-edge, edge), 0f))
                        if (scaling) {
                            val y = (state.firstVisibleItemScrollOffset + focus.y) * scale - focus.y - pan.y
                            state.requestScrollToItem(state.firstVisibleItemIndex, y.roundToInt())
                        }
                    }
                    if (scaling) event.changes.forEach { it.consume() }
                } while (event.changes.any { it.pressed })
            }
        }, state = state, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        items(count) { n ->
            var retry by remember { mutableIntStateOf(0) }
            val frame = pdfFrame(loaded, n, viewport, retry, strip = true)
            val h = (pdfHeight(viewport, frame.ratio) * view.zoom).roundToInt().coerceAtMost(32000)
            val height = with(LocalDensity.current) { h.toDp() }
            Box(Modifier.fillMaxWidth().height(height).clipToBounds(), contentAlignment = Alignment.Center) {
                if (frame.bitmap != null) {
                    Image(frame.bitmap.asImageBitmap(), "第 " + (n + 1) + " 页",
                        Modifier.fillMaxSize().testTag("pdf-sheet-" + n).graphicsLayer {
                            scaleX = view.zoom
                            translationX = view.pan.x
                        }, contentScale = ContentScale.FillBounds)
                    if (view.zoom > 1f) PdfDetail(loaded, n, frame, state, viewport, h, view)
                } else if (frame.failed) {
                    QuietButton(onClick = { retry++ }) { Text("此页无法显示，点此重试") }
                } else CircularProgressIndicator()
            }
        }
    }
}

/** While zoomed, replace the preview with just the visible band rendered at device resolution. */
@Composable
private fun BoxScope.PdfDetail(
    loaded: Loaded, page: Int, frame: PdfFrame, state: LazyListState, viewport: IntSize, height: Int, view: PdfView
) {
    val measured by remember(state, page) {
        derivedStateOf {
            if (state.isScrollInProgress) null
            else state.layoutInfo.visibleItemsInfo.firstOrNull { it.index == page }?.offset
        }
    }
    val offset = measured ?: return
    val top = maxOf(-offset, 0)
    val visible = minOf(height, viewport.height - offset) - top
    if (visible < 8) return
    val band = IntSize(viewport.width, visible)
    val width = minOf(viewport.width * view.zoom, height * frame.ratio)
    val factor = width / minOf(viewport.width.toFloat(), visible * frame.ratio)
    val shift = Offset(view.pan.x, (height - visible) * .5f - top)
    val detail = key(page, offset, height, band, view) {
        produceState<Bitmap?>(null) {
            delay(135)
            value = withContext(Dispatchers.IO) {
                try {
                    PdfBook.render(loaded.source, page, band, PdfView(factor, shift))
                } catch (e: CancellationException) { throw e }
                catch (_: Exception) { null }
            }
        }.value
    } ?: return
    val density = LocalDensity.current
    Image(detail.asImageBitmap(), null, Modifier.align(Alignment.TopCenter)
        .offset(y = with(density) { top.toDp() }).fillMaxWidth()
        .height(with(density) { visible.toDp() }).testTag("pdf-detail-" + page),
        contentScale = ContentScale.FillBounds)
}
