package com.nore07.quietreader

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrixColorFilter
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.Canvas as ComposeCanvas
import androidx.compose.ui.graphics.drawscope.draw
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.zIndex
import androidx.core.graphics.createBitmap
import androidx.core.graphics.withSave
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Both leaves use the real page layout, including the margins, running title and folio.
 * The live page keeps receiving the drag even when the preceding leaf is drawn above it.
 */
@Composable
internal fun <T : Any> BoxScope.TurningPaper(
    motion: PageTurn?, adjacent: T?, preview: @Composable (T) -> Unit, current: @Composable () -> Unit
) {
    val direction = if (adjacent == null) 0 else motion?.direction ?: 0
    val curl = if (motion != null && direction != 0) {
        val colors = MaterialTheme.colorScheme
        Modifier.testTag("curlPaper").curl(motion, direction, colors.background.toArgb(), colors.isNight)
    } else Modifier
    Box(Modifier.matchParentSize().then(if (direction > 0) curl else Modifier)) { current() }
    if (adjacent != null && direction != 0) {
        Box(Modifier.matchParentSize().zIndex(-direction.toFloat())
            .then(if (direction < 0) curl else Modifier).clearAndSetSemantics {}) {
            preview(adjacent)
        }
    }
}

// Record the lifting sheet once. Only the bend and its shadow change while the finger moves.
private fun Modifier.curl(motion: PageTurn, direction: Int, paper: Int, night: Boolean) = drawWithCache {
    var sheet: PaperRenderer? = null
    onDrawWithContent {
        val drag = motion.drag
        if (drag == null || drag.direction != direction || size.isEmpty()) {
            if (direction > 0) drawContent()
            return@onDrawWithContent
        }
        val area = IntSize(size.width.roundToInt(), size.height.roundToInt())
        val renderer = sheet ?: PaperRenderer(area, paper, night) { canvas ->
            draw(this, layoutDirection, ComposeCanvas(canvas), size) {
                this@onDrawWithContent.drawContent()
            }
        }.also { sheet = it }
        val progress = if (direction > 0) drag.fraction else 1f - drag.fraction
        renderer.paint(drawContext.canvas.nativeCanvas, progress, drag.grip, drag.rise)
    }
}

/** Draw the flat faces and the two halves of a cylindrical bend in fold-local space. */
private class PaperRenderer(area: IntSize, paper: Int, private val night: Boolean, drawing: (Canvas) -> Unit) {
    private val sheetWidth = area.width.toFloat()
    private val sheetHeight = area.height.toFloat()
    private val extent = sheetWidth + sheetHeight
    private val bounds = RectF(0f, 0f, sheetWidth, sheetHeight)
    private val bitmap: Bitmap
    private val front = Paint(Paint.FILTER_BITMAP_FLAG)
    private val back = Paint(Paint.FILTER_BITMAP_FLAG)
    private val light = Paint(Paint.ANTI_ALIAS_FLAG)
    private val shine = if (night) 0x2485a4d5 else 0x86fffbe9.toInt()

    init {
        // Bound the transient allocation on tablets and on low-memory phones.
        val cap = if (PdfBook.cacheLimit < PdfBook.MAX_CACHE) 950_000f else 2_000_000f
        val scale = min(1f, sqrt(cap / (sheetWidth * sheetHeight)))
        bitmap = createBitmap((sheetWidth * scale).roundToInt().coerceAtLeast(1),
            (sheetHeight * scale).roundToInt().coerceAtLeast(1))
        bitmap.eraseColor(paper)
        Canvas(bitmap).apply {
            scale(bitmap.width / sheetWidth, bitmap.height / sheetHeight)
            drawing(this)
        }

        // A trace of the actual printing is visible through the reverse of the paper.
        val a = if (night) .105f else .115f
        val tint = if (night) 6f else -5f
        back.colorFilter = ColorMatrixColorFilter(floatArrayOf(
            a, 0f, 0f, 0f, Color.red(paper) * (1f - a) + tint,
            0f, a, 0f, 0f, Color.green(paper) * (1f - a) + tint,
            0f, 0f, a, 0f, Color.blue(paper) * (1f - a) + tint,
            0f, 0f, 0f, 1f, 0f
        ))
    }

    fun paint(canvas: Canvas, progress: Float, grip: Float, rise: Float) {
        val fold = PaperFold(sheetWidth, sheetHeight, progress, grip, rise)
        val r = fold.radius
        if (r < .5f) {
            if (progress < .5f) canvas.drawBitmap(bitmap, null, bounds, front)
            return
        }
        canvas.withSave {
            translate(fold.center, sheetHeight / 2)
            rotate(fold.angle)
            // The lift casts a soft shadow onto the page below.
            gradient(r * .87f, r * 2.45f, 0x62000000, 0x25000000, 0x08000000, Color.TRANSPARENT)
            withSave {
                clipRect(-extent, -extent, 0f, extent)
                unfold(fold)
                drawBitmap(bitmap, null, bounds, front)
            }
            bend(fold, reverse = false)
            gradient(-r * .45f, r, Color.TRANSPARENT, 0x12000000, 0x55000000)
            withSave {
                clipRect(-extent, -extent, 0f, extent)
                translate(fold.arc, 0f)
                scale(-1f, 1f)
                unfold(fold)
                // Shadow along the free edge, including the raised upper/lower corner.
                withSave {
                    clipRect(sheetWidth, 0f, sheetWidth + r, sheetHeight)
                    gradient(sheetWidth, sheetWidth + r * .7f, 0x57000000, 0x18000000, Color.TRANSPARENT)
                }
                withSave {
                    clipRect(0f, -r, sheetWidth, sheetHeight + r)
                    rotate(90f)
                    gradient(-r * .5f, 0f, Color.TRANSPARENT, 0x40000000)
                    gradient(sheetHeight, sheetHeight + r * .5f, 0x40000000, Color.TRANSPARENT)
                }
                for (y in floatArrayOf(0f, sheetHeight)) {
                    withSave {
                        clipRect(sheetWidth, if (y == 0f) -r else y, sheetWidth + r, if (y == 0f) 0f else y + r)
                        light.shader = android.graphics.RadialGradient(sheetWidth, y, r * .6f,
                            0x48000000, Color.TRANSPARENT, Shader.TileMode.CLAMP)
                        drawCircle(sheetWidth, y, r * .6f, light)
                    }
                }
                drawBitmap(bitmap, null, bounds, back)
                clipRect(bounds)
                gradient(sheetWidth - r * .25f, sheetWidth, Color.TRANSPARENT, shine)
            }
            bend(fold, reverse = true)
            gradient(-r * 1.7f, r, Color.TRANSPARENT, 0x0a000000, 0x20000000, shine, 0x48000000)
        }
    }

    private fun Canvas.bend(fold: PaperFold, reverse: Boolean) {
        val strips = 12
        val step = fold.arc / (strips * 2)
        val start = if (reverse) strips else 0
        for (i in start until start + strips) {
            val a = i * step
            val u = fold.project(a)
            val v = fold.project(a + step)
            val scale = (v - u) / step
            withSave {
                clipRect(minOf(u, v) - .45f, -extent, maxOf(u, v) + .45f, extent)
                translate(u - a * scale, 0f)
                scale(scale, 1f)
                unfold(fold)
                drawBitmap(bitmap, null, bounds, if (reverse) back else front)
            }
        }
    }

    private fun Canvas.unfold(fold: PaperFold) {
        rotate(-fold.angle)
        translate(-fold.center, -sheetHeight / 2)
    }

    private fun Canvas.gradient(start: Float, end: Float, vararg stops: Int) {
        light.shader = LinearGradient(start, 0f, end, 0f, stops, null, Shader.TileMode.CLAMP)
        drawRect(start, -extent, end, extent, light)
    }
}
