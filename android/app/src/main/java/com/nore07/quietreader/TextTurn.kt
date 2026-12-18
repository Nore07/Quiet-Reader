package com.nore07.quietreader

import android.util.LruCache
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.core.graphics.withSave
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Cache just the current text block and its neighbours for continuous turns over chapter boundaries. */
internal class Pagination(private val loaded: Loaded, val metrics: PageMetrics) {
    private val pages = LruCache<Position, PageLayout>(3)
    private val bounds = LruCache<Int, IntArray>(3)

    @Composable
    fun at(position: Position): PageLayout? {
        if (metrics.area.width <= 0 || metrics.area.height <= 0) return null
        val chapter = loaded.doc.chapters[position.chapter]
        val chunks = bounds.get(position.chapter) ?: chunkBounds(chapter.text).also { bounds.put(position.chapter, it) }
        val i = segmentAt(chunks, position.offset)
        val block = Position(position.chapter, chunks[i])
        return key(this, block) {
            produceState<PageLayout?>(pages.get(block)) {
                if (value == null) {
                    val formatted = withContext(Dispatchers.Default) {
                        paginate(chapter, block.offset, chunks[i + 1], metrics, loaded.source)
                    }
                    pages.put(block, formatted)
                    value = formatted
                }
            }.value
        }
    }
}

@Composable
private fun preview(
    model: ReaderModel, loaded: Loaded, pages: Pagination, destination: Position?, index: TermIndex, inset: Float
): PageDrawing? {
    if (destination == null) return null
    val layout = pages.at(destination) ?: return null
    val page = layout.indexAt(destination.offset)
    val start = destination.copy(offset = layout.start + layout.edges[page])
    val raw = remember(layout, page) { layout.contents(page) }
    val chapter = loaded.doc.chapters[start.chapter]
    val text = printedText(model, chapter, raw, start, index).contents
    val ink = MaterialTheme.colorScheme.onBackground.toArgb()
    return key(pages, start, text, ink) {
        produceState<PageDrawing?>(null) {
            val lines = withContext(Dispatchers.Default) { textLayout(text, pages.metrics, ink) }
            value = PageDrawing { canvas -> canvas.withSave { translate(inset, 0f); lines.draw(this) } }
        }.value
    }
}

@Composable
internal fun BoxScope.TurningText(
    model: ReaderModel, loaded: Loaded, pages: Pagination, page: Int, layout: PageLayout,
    start: Position, before: Position?, after: Position?, index: TermIndex, selection: TextSelection,
    turn: (Int) -> Unit
) {
    val metrics = pages.metrics
    val inset = with(LocalDensity.current) { metrics.appearance.margin.dp.roundToPx() }
    val area = IntSize(metrics.area.width + 2 * inset, metrics.area.height)
    val motion = rememberPageTurn(start to metrics, turn)
    val view = remember { arrayOfNulls<PageText>(1) }
    val current = remember(inset) {
        PageDrawing { canvas -> canvas.withSave { translate(inset.toFloat(), 0f); view[0]?.draw(this) } }
    }
    val raw = remember(layout, page) { layout.contents(page) }
    ReadableText(model, loaded, metrics, raw, start, index, selection, Modifier.fillMaxSize(), motion,
        placed = { view[0] = it }, turn = turn)
    val previous = preview(model, loaded, pages, before, index, inset.toFloat())
    val next = preview(model, loaded, pages, after, index, inset.toFloat())
    TurningPaper(motion, area, current, if (motion.direction > 0) next else previous)
}
