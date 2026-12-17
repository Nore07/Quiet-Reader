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

// Layout's API 23 constant is the same as the API 29 LineBreaker constant in the newer SDK annotations.
@android.annotation.SuppressLint("WrongConstant")
fun paginate(chapter: Chapter, start: Int, end: Int, metrics: PageMetrics, source: File? = null): PageLayout {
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
    val paint = TextPaint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
        textSize = metrics.sizePx
        typeface = metrics.typeface
        letterSpacing = metrics.spacing
    }
    val layout = StaticLayout.Builder.obtain(styled, 0, styled.length, paint, metrics.area.width)
        .setIncludePad(false)
        .setBreakStrategy(Layout.BREAK_STRATEGY_SIMPLE)
        .setHyphenationFrequency(Layout.HYPHENATION_FREQUENCY_NONE)
        .setLineSpacing(0f, metrics.lines)
        .build()
    val n = layout.lineCount
    val edges = pageBreaks(IntArray(n + 1, layout::getLineStart), IntArray(n + 1, layout::getLineTop), metrics.area.height)
    return PageLayout(start, styled, edges)
}

@android.annotation.SuppressLint("WrongConstant")
class PageText(context: Context) : TextView(context) {
    var turn: (Int) -> Unit = {}
    var tap: (Float, Float) -> Unit = { _,_ -> }
    private var beginX = 0f
    private var beginY = 0f
    private var blocked = false
    private val slop = ViewConfiguration.get(context).scaledTouchSlop
    private var bound: CharSequence? = null
    private var applied: PageMetrics? = null

    init {
        setPadding(0, 0, 0, 0)
        includeFontPadding = false
        breakStrategy = Layout.BREAK_STRATEGY_SIMPLE
        hyphenationFrequency = Layout.HYPHENATION_FREQUENCY_NONE
        if (android.os.Build.VERSION.SDK_INT >= 28) isFallbackLineSpacing = false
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
            text = contents
            bound = contents
        }
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                beginX = event.x
                beginY = event.y
                blocked = hasSelection()
            }
            MotionEvent.ACTION_POINTER_DOWN, MotionEvent.ACTION_CANCEL -> blocked = true
            MotionEvent.ACTION_UP -> {
                val dx = event.x - beginX
                val dy = event.y - beginY
                if (!blocked && !hasSelection()) {
                    if (abs(dx) > slop * 2 && abs(dx) > abs(dy) * 1.3f) {
                        turn(if (dx < 0) 1 else -1)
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
        super.performClick()
        val (x, y) = touch ?: (width / 2f to height / 2f)
        touch = null
        tap(x, y)
        return true
    }
}
