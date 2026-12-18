package com.nore07.quietreader

import android.content.Context
import android.graphics.Paint
import android.graphics.Typeface
import android.text.Layout
import android.text.Spannable
import android.text.SpannableString
import android.text.StaticLayout
import android.text.TextPaint
import android.text.style.LineHeightSpan
import android.text.style.RelativeSizeSpan
import android.text.style.StyleSpan
import android.text.style.UnderlineSpan
import android.view.MotionEvent
import android.view.ActionMode
import android.view.Menu
import android.view.MenuItem
import android.text.Selection
import android.view.textclassifier.TextClassifier
import android.view.ViewConfiguration
import android.widget.TextView
import androidx.compose.ui.unit.IntSize
import java.io.File
import kotlin.math.abs

data class PageMetrics(
    val area: IntSize, val appearance: Appearance, val sizePx: Float, val gapPx: Int
) {
    val typeface: Typeface get() = Typeface.create(appearance.font.family, Typeface.NORMAL)
    val spacing: Float get() = appearance.spacing / 100f
    val lines: Float get() = appearance.leading / 100f
}

private class ParagraphSpace(private val px: Int) : LineHeightSpan {
    override fun chooseHeight(text: CharSequence, start: Int, end: Int, spanstartv: Int, v: Int, fm: Paint.FontMetricsInt) {
        if (end > start && text[end - 1] == '\n') {
            fm.descent += px
            fm.bottom += px
        }
    }
}

class PageLayout(val start: Int, val text: CharSequence, val edges: IntArray) {
    fun indexAt(offset: Int) = segmentAt(edges, offset - start)
    fun contents(page: Int): CharSequence {
        val low = edges[page]
        var high = edges[page + 1]
        if (high > low && text[high - 1] == '\n') high--
        return text.subSequence(low, high)
    }
}

internal fun styleRange(chapter: Chapter, start: Int, end: Int, metrics: PageMetrics, source: File?): SpannableString {
    val styled = SpannableString(chapter.text.substring(start, end))
    fun mark(span: Any, a: Int, b: Int) {
        val lo = maxOf(a, start) - start
        val hi = minOf(b, end) - start
        if (lo < hi) styled.setSpan(span, lo, hi, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
    }
    if (chapter.headings.isEmpty() && start == 0 && styled.startsWith(chapter.title) && chapter.title.length < 80) {
        styled.setSpan(RelativeSizeSpan(1.25f), 0, chapter.title.length, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
        styled.setSpan(StyleSpan(Typeface.BOLD), 0, chapter.title.length, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
    }
    chapter.headings.forEach {
        mark(RelativeSizeSpan(if (it.level == 1) 1.25f else 1.1f), it.start, it.end)
        mark(StyleSpan(Typeface.BOLD), it.start, it.end)
    }
    chapter.links.forEach { mark(UnderlineSpan(), it.start, it.end) }
    if (source != null && chapter.images.isNotEmpty()) styled.prepareImages(source, chapter.images, start, metrics)
    styled.setSpan(ParagraphSpace(metrics.gapPx), 0, styled.length, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
    return styled
}

fun paginate(chapter: Chapter, start: Int, end: Int, metrics: PageMetrics, source: File? = null): PageLayout {
    val styled = styleRange(chapter, start, end, metrics, source)
    val layout = textLayout(styled, metrics, android.graphics.Color.BLACK)
    val n = layout.lineCount
    val edges = pageBreaks(IntArray(n + 1, layout::getLineStart), IntArray(n + 1, layout::getLineTop), metrics.area.height)
    return PageLayout(start, styled, edges)
}

// Layout's API 23 constant is the same as the API 29 LineBreaker constant in the newer SDK annotations.
@android.annotation.SuppressLint("WrongConstant")
internal fun textLayout(styled: CharSequence, metrics: PageMetrics, ink: Int): StaticLayout {
    val paint = TextPaint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
        textSize = metrics.sizePx
        typeface = metrics.typeface
        letterSpacing = metrics.spacing
        color = ink
    }
    return StaticLayout.Builder.obtain(styled, 0, styled.length, paint, metrics.area.width)
        .setIncludePad(false)
        .setBreakStrategy(Layout.BREAK_STRATEGY_SIMPLE)
        .setHyphenationFrequency(Layout.HYPHENATION_FREQUENCY_NONE)
        .setLineSpacing(0f, metrics.lines)
        .build()
}

enum class TextAction(val label: String) { Create("建词条"), Alias("加别名"), Search("搜索"), Bookmark("书签") }
data class SelectedWords(val text: String, val from: Int)

@android.annotation.SuppressLint("WrongConstant")
class PageText(context: Context) : TextView(context) {
    internal var motion: PageTurn? = null
    var tap: (Float, Float) -> Unit = { _,_ -> }
    var selectionChanged: (SelectedWords?) -> Unit = {}
    var selectionAction: (SelectedWords, TextAction) -> Unit = { _, _ -> }
    private var actionMode: ActionMode? = null
    private var handlingNative = false
    private var nativeCancelled = false
    private var beginX = 0f
    private var beginY = 0f
    private var blocked = false
    private val slop = ViewConfiguration.get(context).scaledTouchSlop
    private var bound: CharSequence? = null
    private var applied: PageMetrics? = null
    val defaultHighlight = highlightColor

    init {
        setPadding(0, 0, 0, 0)
        includeFontPadding = false
        breakStrategy = Layout.BREAK_STRATEGY_SIMPLE
        hyphenationFrequency = Layout.HYPHENATION_FREQUENCY_NONE
        if (android.os.Build.VERSION.SDK_INT >= 28) isFallbackLineSpacing = false
        setTextIsSelectable(true)
        setTextClassifier(TextClassifier.NO_OP)
        customSelectionActionModeCallback = object : ActionMode.Callback {
            override fun onCreateActionMode(mode: ActionMode, menu: Menu): Boolean {
                actionMode = mode
                TextAction.entries.forEachIndexed { i, item ->
                    menu.add(0, 0x715100 + i, i, item.label).setShowAsAction(MenuItem.SHOW_AS_ACTION_IF_ROOM)
                }
                return true
            }
            override fun onPrepareActionMode(mode: ActionMode, menu: Menu) = false
            override fun onActionItemClicked(mode: ActionMode, item: MenuItem): Boolean {
                val choice = TextAction.entries.getOrNull(item.itemId - 0x715100) ?: return false
                useSelection(choice)
                return true
            }
            override fun onDestroyActionMode(mode: ActionMode) {
                if (actionMode === mode) actionMode = null
            }
        }
        isClickable = true
    }

    fun display(contents: CharSequence, metrics: PageMetrics, ink: Int) {
        if (applied != metrics) {
            setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, metrics.sizePx)
            typeface = metrics.typeface
            letterSpacing = metrics.spacing
            setLineSpacing(0f, metrics.lines)
            applied = metrics
        }
        if (currentTextColor != ink) setTextColor(ink)
        if (bound !== contents) {
            if (hasSelection()) clearSelectionState()
            setText(contents, BufferType.SPANNABLE)
            bound = contents
        }
    }

    private fun words(): SelectedWords? {
        val a = minOf(selectionStart, selectionEnd)
        val b = maxOf(selectionStart, selectionEnd)
        if (a < 0 || b > text.length || a == b) return null
        val selected = text.subSequence(a, b).toString()
        val start = selected.indexOfFirst { !it.isWhitespace() }
        if (start < 0) return null
        return SelectedWords(selected.trim(), a + start)
    }

    override fun onSelectionChanged(selStart: Int, selEnd: Int) {
        super.onSelectionChanged(selStart, selEnd)
        if (isAttachedToWindow && bound != null) post { if (isAttachedToWindow) selectionChanged(words()) }
    }

    fun clearSelectionState() {
        actionMode?.finish()
        (text as? Spannable)?.let(Selection::removeSelection)
        selectionChanged(null)
    }

    fun useSelection(choice: TextAction) {
        val selected = words() ?: return
        clearSelectionState()
        selectionAction(selected, choice)
    }

    private fun nativeTouch(event: MotionEvent, cancel: Boolean = false) {
        if (nativeCancelled) return
        val forwarded = if (cancel) MotionEvent.obtain(event).apply { action = MotionEvent.ACTION_CANCEL } else event
        handlingNative = true
        try { super.onTouchEvent(forwarded) }
        finally {
            handlingNative = false
            if (cancel) { forwarded.recycle(); nativeCancelled = true }
        }
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                beginX = event.x
                beginY = event.y
                blocked = hasSelection() || motion?.settling == true
                nativeCancelled = false
                nativeTouch(event)
            }
            MotionEvent.ACTION_POINTER_DOWN, MotionEvent.ACTION_CANCEL -> {
                blocked = true
                motion?.finish(0L, cancel = true)
                nativeTouch(event, cancel = true)
            }
            MotionEvent.ACTION_MOVE -> {
                val dx = event.x - beginX
                val dy = event.y - beginY
                val drag = abs(dx) > slop || abs(dy) > slop
                nativeTouch(event, cancel = drag && !blocked && !hasSelection())
                if (!blocked && !hasSelection() && (motion?.drag != null || (drag && abs(dx) > abs(dy) * 1.3f))) {
                    motion?.move(dx, dy, beginY, width, height)
                }
            }
            MotionEvent.ACTION_UP -> {
                val dx = event.x - beginX
                val dy = event.y - beginY
                val longPress = event.eventTime - event.downTime >= ViewConfiguration.getLongPressTimeout()
                val selecting = blocked || hasSelection()
                nativeTouch(event, cancel = !selecting && !longPress)
                if (selecting && blocked && abs(dx) < slop && abs(dy) < slop && !longPress) {
                    clearSelectionState()
                } else if (!selecting && !hasSelection()) {
                    if (motion?.drag != null || (abs(dx) > slop * 2 && abs(dx) > abs(dy) * 1.3f)) {
                        motion?.move(dx, dy, beginY, width, height)
                        motion?.finish(event.eventTime - event.downTime)
                    } else if (abs(dx) < slop && abs(dy) < slop &&
                        event.eventTime - event.downTime < ViewConfiguration.getLongPressTimeout()) {
                        touch = event.x to event.y
                        performClick()
                    }
                }
            }
        }
        return true
    }

    private var touch: Pair<Float, Float>? = null

    /** Ignore the blank remainder of short lines instead of triggering the last word. */
    fun hitOffset(x: Float, y: Float): Int? {
        val lines = layout ?: return null
        val localX = x - totalPaddingLeft + scrollX
        val localY = y.toInt() - totalPaddingTop + scrollY
        if (localY !in 0 until lines.height) return null
        val line = lines.getLineForVertical(localY)
        if (localX < lines.getLineLeft(line) || localX >= lines.getLineRight(line)) return null
        var offset = lines.getOffsetForHorizontal(line, localX)
        if (offset > lines.getLineStart(line) && lines.getPrimaryHorizontal(offset) > localX) offset--
        if (offset >= text.length) return null
        if (offset > 0 && text[offset].isLowSurrogate()) offset--
        return offset
    }

    override fun performClick(): Boolean {
        if (handlingNative || hasSelection()) return true
        super.performClick()
        val (x, y) = touch ?: (width / 2f to height / 2f)
        touch = null
        tap(x, y)
        return true
    }
}
