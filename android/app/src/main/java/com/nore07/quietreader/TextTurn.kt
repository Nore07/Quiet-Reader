package com.nore07.quietreader

import android.text.StaticLayout
import android.util.LruCache
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.graphics.toArgb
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

internal data class TextPreview(val start: Position, val end: Int, val endsChapter: Boolean, val lines: StaticLayout)

@Composable
internal fun Pagination.preview(
    model: ReaderModel, loaded: Loaded, destination: Position?, index: TermIndex
): TextPreview? {
    if (destination == null) return null
    val layout = at(destination) ?: return null
    val page = layout.indexAt(destination.offset)
    val start = destination.copy(offset = layout.start + layout.edges[page])
    val raw = remember(layout, page) { layout.contents(page) }
    val chapter = loaded.doc.chapters[start.chapter]
    val text = printedText(model, chapter, raw, start, index).contents
    val ink = MaterialTheme.colorScheme.onBackground.toArgb()
    return key(this, start, text, ink) {
        produceState<TextPreview?>(null) {
            val lines = withContext(Dispatchers.Default) { textLayout(text, metrics, ink) }
            val endsChapter = layout.start + layout.edges[page + 1] == chapter.text.length
            value = TextPreview(start, layout.start + layout.edges[page + 1], endsChapter, lines)
        }.value
    }
}
