package com.nore07.quietreader

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import android.util.LruCache
import androidx.core.graphics.createBitmap
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.IntSize
import java.io.File
import java.io.IOException
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

data class PdfView(val zoom: Float = 1f, val pan: Offset = Offset.Zero) {
    fun transform(factor: Float, travel: Offset, focus: Offset, size: IntSize, ratio: Float): PdfView {
        if (size.width <= 0 || size.height <= 0 || !factor.isFinite() || factor <= 0) return this
        val scale = (zoom * factor).coerceIn(1f, 5f)
        if (scale <= 1.01f) return PdfView()
        val center = Offset(size.width / 2f, size.height / 2f)
        val offset = (pan - focus + center) * (scale / zoom) + focus - center + travel
        val fitWidth = min(size.width.toFloat(), size.height * ratio)
        val fitHeight = fitWidth / ratio
        val maxX = max(0f, (fitWidth * scale - size.width) / 2)
        val maxY = max(0f, (fitHeight * scale - size.height) / 2)
        return PdfView(scale, Offset(offset.x.coerceIn(-maxX, maxX), offset.y.coerceIn(-maxY, maxY)))
    }
}

object PdfBook {
    const val MAX_CACHE = 16 * 1024 * 1024
    const val MAX_PAGES = 3000
    private const val MAX_PIXELS = 2_400_000
    private val cache = object : LruCache<String, Bitmap>(MAX_CACHE) {
        override fun sizeOf(key: String, value: Bitmap) = value.allocationByteCount
    }
    val cacheBytes get() = cache.size()
    internal val cacheLimit get() = cache.maxSize()
    @Synchronized internal fun configureCache(lowRam: Boolean) {
        clear()
        cache.resize(if (lowRam) MAX_CACHE / 2 else MAX_CACHE)
    }
    fun clear() = cache.evictAll()

    private fun <T> withRenderer(file: File, action: (PdfRenderer) -> T): T {
        val descriptor = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
        val renderer = try {
            PdfRenderer(descriptor)
        } catch (e: Exception) {
            descriptor.close()
            throw e
        }
        return renderer.use(action)
    }

    private fun checkSize(page: PdfRenderer.Page) {
        require(page.width in 1..100_000 && page.height in 1..100_000) { "PDF 页面尺寸异常" }
    }

    fun read(file: File): Document {
        val magic = file.inputStream().use { input ->
            val buffer = ByteArray(1024)
            val count = input.read(buffer)
            count > 0 && String(buffer, 0, count, Charsets.ISO_8859_1).contains("%PDF-")
        }
        require(magic) { "无法识别 PDF 文件" }
        try {
            return withRenderer(file) { renderer ->
                val n = renderer.pageCount
                require(n > 0) { "PDF 中没有可阅读的页面" }
                require(n <= MAX_PAGES) { "PDF 超过 3000 页，建议分卷阅读" }
                renderer.openPage(0).use(::checkSize)
                Document(List(n) { i -> Chapter("第 " + (i + 1) + " 页", "\uFFFC", "page-" + (i + 1)) }, pdf = true)
            }
        } catch (_: SecurityException) {
            throw IllegalArgumentException("PDF 需要密码或限制访问，暂不支持")
        } catch (_: IOException) {
            throw IllegalArgumentException("PDF 已损坏或无法打开")
        } catch (_: IllegalStateException) {
            throw IllegalArgumentException("PDF 文件内容无效")
        }
    }

    fun ratio(file: File, index: Int): Float = withRenderer(file) { renderer ->
        renderer.openPage(index).use { page ->
            checkSize(page)
            page.width.toFloat() / page.height
        }
    }

    /** Rasterize the visible viewport, including at 5x. Never allocate the full zoomed page. */
    @Synchronized
    fun render(file: File, index: Int, viewport: IntSize, view: PdfView): Bitmap {
        require(viewport.width > 0 && viewport.height > 0)
        val key = file.absolutePath + "@" + file.lastModified() + ":" + index + ":" + viewport
        if (view == PdfView()) cache.get(key)?.let { return it }
        val pixels = viewport.width.toDouble() * viewport.height
        val pixelLimit = if (cacheLimit < MAX_CACHE) MAX_PIXELS / 2 else MAX_PIXELS
        val downsample = min(1f, sqrt(pixelLimit / pixels).toFloat())
        val w = (viewport.width * downsample).roundToInt().coerceAtLeast(1)
        val h = (viewport.height * downsample).roundToInt().coerceAtLeast(1)
        val bitmap = withRenderer(file) { renderer ->
            renderer.openPage(index).use { page ->
                checkSize(page)
                val scale = min(w.toFloat() / page.width, h.toFloat() / page.height) * view.zoom
                val matrix = Matrix().apply {
                    setScale(scale, scale)
                    postTranslate((w - page.width * scale) / 2 + view.pan.x * downsample,
                        (h - page.height * scale) / 2 + view.pan.y * downsample)
                }
                createBitmap(w, h, Bitmap.Config.ARGB_8888).also {
                    it.eraseColor(Color.WHITE)
                    page.render(it, null, matrix, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                }
            }
        }
        if (view == PdfView()) cache.put(key, bitmap)
        return bitmap
    }
}
