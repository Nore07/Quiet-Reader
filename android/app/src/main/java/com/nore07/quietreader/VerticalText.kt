package com.nore07.quietreader

import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private data class ScrollFrame(val first: Int, val offset: Int, val moving: Boolean, val end: Boolean)

// The observer can be resumed by a background snapshot writer. Reading Android text layouts
// and forcing a LazyColumn remeasure must always run on Android's UI thread.
@Composable
internal fun ReadingScrollEffect(state: LazyListState, model: ReaderModel, follow: suspend (Long) -> Unit) {
    val seek = model.seekId
    LaunchedEffect(state, seek) {
        withContext(Dispatchers.Main.immediate) { follow(seek) }
    }
}

/** Track gestures only after a seek has located its line. Do not quantize explicit bookmarks to line starts. */
internal suspend fun LazyListState.trackReading(
    model: ReaderModel, loaded: Loaded, seek: Long, locate: (Int, Int, Boolean) -> Position?
) {
    var following = false
    snapshotFlow {
        ScrollFrame(firstVisibleItemIndex, firstVisibleItemScrollOffset, isScrollInProgress, !canScrollForward)
    }.collect { frame ->
        if (model.seekId != seek || model.active !== loaded || model.readingMode != ReadingMode.Scroll) return@collect
        if (frame.moving) following = true
        if (following) {
            val anchor = locate(frame.first, frame.offset, frame.end)
            if (anchor != null) {
                model.scrolledTo(anchor, frame.end, !frame.moving)
                following = frame.moving
            }
        } else if (!loaded.doc.pdf) {
            model.reachedEnd(frame.end)
        }
    }
}

@Composable
internal fun VerticalText(
    model: ReaderModel, loaded: Loaded, metrics: PageMetrics, index: TermIndex, selection: TextSelection
) {
    val doc = loaded.doc
    val slices = remember(doc) { flowBlocks(doc) }
    val state = remember(metrics) { LazyListState(slices.indexFor(model.position)) }
    val views = remember(state) { mutableStateMapOf<Int, PageText>() }
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    ReadingScrollEffect(state, model) { seek ->
        val target = model.position
        val n = slices.indexFor(target)
        val block = slices[n]
        state.scrollToItem(n)
        val view = snapshotFlow { views[n] }.filterNotNull().first()
        val layout = view.layout
        val offset = (target.offset - block.start).coerceIn(0, view.text.length)
        val top = layout.getLineTop(layout.getLineForOffset(offset))
        if (top > 0) state.scrollToItem(n, top)
        state.trackReading(model, loaded, seek) { first, y, end ->
            val visible = slices[first]
            val lines = views[first]?.layout
            when {
                end && visible.chapter != doc.chapters.lastIndex -> Position(doc.chapters.lastIndex)
                lines == null -> null
                else -> Position(visible.chapter, visible.start + lines.getLineStart(lines.getLineForVertical(y)))
            }
        }
    }
    val feedback = pageFeedback(model)
    val viewportOrigin = remember { IntArray(2) }
    fun scroll(direction: Int) {
        if (direction > 0 && !state.canScrollForward) model.notify("已到全书末尾")
        else if (direction < 0 && !state.canScrollBackward) model.notify("已到全书开头")
        else scope.launch {
            val line = metrics.sizePx * metrics.lines
            val moved = state.animateScrollBy(direction * (metrics.area.height - line * 1.4f).coerceAtLeast(line))
            if (moved != 0f) feedback()
        }
    }
    VolumePaging(model, selection.owner == null, ::scroll)
    // Native text handles the words first. Gaps and the end of short books remain tappable.
    LazyColumn(Modifier.fillMaxSize().testTag("verticalText")
        .onGloballyPositioned { viewportOrigin[1] = it.positionInWindow().y.toInt() }.pointerInput(state) {
        detectTapGestures { point ->
            when {
                selection.owner != null -> selection.owner?.clearSelectionState()
                model.menu -> model.menu = false
                else -> model.tapArea(point.x / size.width, point.y / size.height, ::scroll)
            }
        }
    }, state = state) {
        items(slices.size) { n ->
            val block = slices[n]
            val chapter = doc.chapters[block.chapter]
            val last = block.end == chapter.text.length
            val newLine = chapter.text[block.end - 1] == '\n'
            val end = if (newLine && block.end > block.start + 1) block.end - 1 else block.end
            val hasArt = remember(block) { chapter.images.any { it.offset in block.start until end } }
            val raw = if (hasArt) {
                produceState<CharSequence?>(null, metrics, block) {
                    value = withContext(Dispatchers.IO) {
                        styleRange(chapter, block.start, end, metrics, loaded.source)
                    }
                }.value
            } else remember(block, metrics) { styleRange(chapter, block.start, end, metrics, null) }
            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                if (raw != null) {
                    ReadableText(model, loaded, metrics, raw, Position(block.chapter, block.start), index, selection,
                        Modifier.fillMaxWidth().testTag("scroll-block-" + block.chapter + "-" + block.start),
                        viewportY = { view, y ->
                            val location = IntArray(2)
                            view.getLocationInWindow(location)
                            y + location[1] - viewportOrigin[1]
                        },
                        placed = { view -> if (view == null) views.remove(n) else views[n] = view }, turn = ::scroll)
                } else Spacer(Modifier.height(with(density) { (metrics.area.height * .55f).toDp() }))
                if (last && n < slices.lastIndex) {
                    HorizontalDivider(Modifier.width(52.dp).padding(vertical = 22.dp),
                        color = MaterialTheme.colorScheme.outlineVariant)
                } else if (!last) {
                    val spacing = metrics.sizePx * (metrics.lines - 1f) + if (newLine) metrics.gapPx else 0
                    Spacer(Modifier.height(with(density) { spacing.toDp() }))
                }
            }
        }
    }
}
