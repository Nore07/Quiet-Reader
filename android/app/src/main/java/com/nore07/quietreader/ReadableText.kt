package com.nore07.quietreader

import android.text.Spannable
import android.text.SpannableString
import android.text.style.BackgroundColorSpan
import android.text.style.ForegroundColorSpan
import android.text.style.UnderlineSpan
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal class TextSelection {
    var owner by mutableStateOf<PageText?>(null)
    fun changed(view: PageText, words: SelectedWords?) {
        if (words != null) owner = view
        else if (owner === view) owner = null
    }
}

internal data class PrintedText(val contents: CharSequence, val marks: List<TermMark>, val highlight: Int)

@Composable
internal fun printedText(
    model: ReaderModel, chapter: Chapter, raw: CharSequence, start: Position, index: TermIndex
): PrintedText {
    val color = MaterialTheme.colorScheme
    val marks = remember(index, start, raw.length) {
        index.matches(chapter.text, start.offset, start.offset + raw.length)
    }
    val displayed = if (raw.hasImages()) key(raw) {
        produceState(raw) {
            value = withContext(Dispatchers.IO) { raw.materializeImages() }
        }.value
    } else raw
    val match = model.search.hit?.takeIf { it.position.chapter == start.chapter }
    val highlight = if (color.isNight) color.secondaryContainer.toArgb() else 0x97d8a12c.toInt()
    val contents = remember(displayed, match, marks, color.primary, highlight, start) {
        if (match == null && marks.isEmpty()) displayed else SpannableString(displayed).apply {
            marks.forEach { mark ->
                val a = maxOf(0, mark.start - start.offset)
                val b = minOf(length, mark.end - start.offset)
                if (b > a) {
                    setSpan(UnderlineSpan(), a, b, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
                    setSpan(ForegroundColorSpan(color.primary.toArgb()), a, b, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
                }
            }
            if (match != null) {
                val a = maxOf(0, match.position.offset - start.offset)
                val b = minOf(length, match.position.offset + match.length - start.offset)
                if (b > a) setSpan(BackgroundColorSpan(highlight), a, b, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
            }
        }
    }
    return PrintedText(contents, marks, highlight)
}

@Composable
internal fun ReadableText(
    model: ReaderModel, loaded: Loaded, metrics: PageMetrics, raw: CharSequence,
    start: Position, index: TermIndex, selection: TextSelection, modifier: Modifier,
    motion: PageTurn? = null, viewportY: ((PageText, Float) -> Float)? = null,
    placed: (PageText?) -> Unit = {}, turn: (Int) -> Unit
) {
    val color = MaterialTheme.colorScheme
    val chapter = loaded.doc.chapters[start.chapter]
    val (contents, marks, highlight) = printedText(model, chapter, raw, start, index)
    val ref = remember { arrayOfNulls<PageText>(1) }
    val ink = color.onBackground.toArgb()
    AndroidView(
        factory = { PageText(it).also { view -> ref[0] = view } },
        modifier = modifier.onGloballyPositioned { placed(ref[0]) }.semantics {
            customActions = listOf(
                CustomAccessibilityAction("上一页") { turn(-1); true },
                CustomAccessibilityAction("下一页") { turn(1); true },
                CustomAccessibilityAction("阅读菜单") { model.menu = true; true }
            )
        },
        onReset = null,
        onRelease = { view ->
            selection.changed(view, null)
            placed(null)
        },
        update = { view ->
            view.selectionChanged = { selection.changed(view, it) }
            view.selectionAction = { words, action ->
                model.selection(words.text, start.copy(offset = start.offset + words.from), action)
            }
            view.highlightColor = if (color.isNight) highlight else view.defaultHighlight
            view.display(contents, metrics, ink)
            view.motion = motion
            view.tap = { x, y ->
                val hit = view.hitOffset(x, y)?.plus(start.offset)
                val link = hit?.let { offset -> chapter.links.firstOrNull { offset in it.start until it.end } }
                val term = hit?.let { offset -> marks.firstOrNull { offset in it.start until it.end }?.term }
                when {
                    model.menu -> model.menu = false
                    term != null -> model.showTerm(term)
                    link != null -> {
                        val target = loaded.doc.follow(link.target)
                        if (target != null) model.navigate(target) else model.notify("未找到书内链接目标")
                    }
                    else -> model.tapArea(x / metrics.area.width,
                        (viewportY?.invoke(view, y) ?: y) / metrics.area.height, turn)
                }
            }
        }
    )
}
