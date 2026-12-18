package com.nore07.quietreader

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.text.Spannable
import android.text.SpannableString
import android.text.Spanned
import android.text.style.ReplacementSpan
import android.util.LruCache
import androidx.core.graphics.scale
import java.io.File
import java.io.FileDescriptor
import java.util.zip.ZipFile
import kotlin.math.min
import kotlin.math.roundToInt

/** Keep compressed entries on disk. Only visible illustrations and shelf covers are decoded. */
object EpubImages {
    private const val MAX_CACHE = 8 * 1024 * 1024
    private val cached = object : LruCache<String, Bitmap>(MAX_CACHE) {
        override fun sizeOf(key: String, value: Bitmap) = value.allocationByteCount
    }

    internal val cacheLimit get() = cached.maxSize()
    internal fun configureCache(lowRam: Boolean) {
        clear()
        cached.resize(if (lowRam) MAX_CACHE / 2 else MAX_CACHE)
    }
    fun clear() = cached.evictAll()

    const val MAX_THUMB_SOURCE = 12L * 1024 * 1024
    const val THUMB_WIDTH = 192
    const val THUMB_HEIGHT = 288

    /** Do not put scan previews in the shelf cache. Document descriptors can be reused. */
    internal fun thumbnail(archive: ZipFile, path: String): Bitmap? {
        val entry = archive.getEntry(path) ?: return null
        if (entry.size !in 1..MAX_THUMB_SOURCE) return null
        return thumbnail { options ->
            archive.getInputStream(entry).use { BitmapFactory.decodeStream(it, null, options) }
        }
    }

    internal fun thumbnail(descriptor: FileDescriptor): Bitmap? =
        thumbnail { BitmapFactory.decodeFileDescriptor(descriptor, null, it) }

    private inline fun thumbnail(read: (BitmapFactory.Options) -> Bitmap?): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        read(bounds)
        val w = bounds.outWidth
        val h = bounds.outHeight
        if (!validSize(w, h)) return null
        var sample = 1
        while (w / sample > THUMB_WIDTH * 2 || h / sample > THUMB_HEIGHT * 2) sample *= 2
        val image = read(BitmapFactory.Options().apply { inSampleSize = sample }) ?: return null
        val scale = min(THUMB_WIDTH.toFloat() / image.width, THUMB_HEIGHT.toFloat() / image.height)
        if (scale >= 1f) return image
        return image.scale((image.width * scale).roundToInt().coerceAtLeast(1),
            (image.height * scale).roundToInt().coerceAtLeast(1), true)
    }

    private fun validSize(w: Int, h: Int) = w in 1..16_384 && h in 1..16_384 && w.toLong() * h <= 64_000_000

    private fun read(file: File, path: String, options: BitmapFactory.Options): Bitmap? =
        ZipFile(file).use { archive ->
            val entry = archive.getEntry(path) ?: return null
            if (entry.size !in 1..MAX_THUMB_SOURCE) return null
            archive.getInputStream(entry).use { BitmapFactory.decodeStream(it, null, options) }
        }

    fun dimensions(file: File, path: String): Pair<Int, Int>? = try {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        read(file, path, bounds)
        if (validSize(bounds.outWidth, bounds.outHeight)) {
            bounds.outWidth to bounds.outHeight
        } else null
    } catch (_: Exception) { null }

    fun decode(file: File, path: String, width: Int, height: Int): Bitmap? {
        val key = file.absolutePath + "@" + file.lastModified() + "/" + path + "-" + width + "-" + height
        cached.get(key)?.let { return it }
        if (width <= 0 || height <= 0) return null
        val (w, h) = dimensions(file, path) ?: return null
        var sample = 1
        val pixels = if (cacheLimit < MAX_CACHE) 700_000 else 1_400_000
        while ((w / sample > width * 2 || h / sample > height * 2) ||
            (w.toLong() * h / sample / sample > pixels)) sample *= 2
        return try {
            val bitmap = read(file, path, BitmapFactory.Options().apply { inSampleSize = sample }) ?: return null
            cached.put(key, bitmap)
            bitmap
        } catch (_: Exception) { null }
    }
}

private class IllustrationSpan(
    private val file: File,
    private val image: Illustration,
    private val lineWidth: Int,
    private val height: Int,
    private val width: Int,
    private val bitmap: Bitmap? = null
) : ReplacementSpan() {
    fun decoded() = IllustrationSpan(file, image, lineWidth, height, width,
        EpubImages.decode(file, image.path, width, height))

    override fun getSize(paint: Paint, text: CharSequence?, start: Int, end: Int, fm: Paint.FontMetricsInt?): Int {
        fm?.also { it.ascent = -height; it.top = -height; it.descent = 0; it.bottom = 0 }
        return lineWidth
    }

    override fun draw(canvas: Canvas, text: CharSequence, start: Int, end: Int, x: Float,
        top: Int, y: Int, bottom: Int, paint: Paint) {
        val left = x.toInt() + (lineWidth - width) / 2
        if (bitmap != null) {
            canvas.drawBitmap(bitmap, null, Rect(left, y - height, left + width, y), Paint(Paint.FILTER_BITMAP_FLAG))
        } else {
            val label = image.description.ifBlank { "插图" }
            val count = paint.breakText(label, true, lineWidth.toFloat(), null)
            canvas.drawText(label, 0, count, x, y.toFloat(), paint)
        }
    }
}

fun Spannable.prepareImages(file: File, images: List<Illustration>, start: Int, metrics: PageMetrics) {
    val area = metrics.area
    val maxH = ((area.height - metrics.gapPx * 2) / metrics.lines).toInt().coerceAtLeast(1)
    val sizes = mutableMapOf<String, Pair<Int, Int>?>()
    images.asSequence().filter { it.offset >= start && it.offset - start < length }.take(120).forEach { image ->
        val size = sizes.getOrPut(image.path) { EpubImages.dimensions(file, image.path) }
        val w = size?.first ?: area.width
        val h = size?.second ?: metrics.sizePx.toInt()
        val factor = min(area.width.toDouble() / w, maxH.toDouble() / h).coerceAtMost(2.0)
        val span = IllustrationSpan(file, image, area.width, (h * factor).roundToInt().coerceAtLeast(1),
            (w * factor).roundToInt().coerceAtLeast(1))
        if (android.os.Build.VERSION.SDK_INT >= 30) span.contentDescription = image.description.ifBlank { "书中插图" }
        val offset = image.offset - start
        setSpan(span, offset, offset + 1, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
    }
}

fun CharSequence.hasImages() = this is Spanned && getSpans(0, length, IllustrationSpan::class.java).isNotEmpty()

fun CharSequence.materializeImages(): CharSequence {
    val result = SpannableString(this)
    result.getSpans(0, length, IllustrationSpan::class.java).forEach { span ->
        val start = result.getSpanStart(span)
        val end = result.getSpanEnd(span)
        result.removeSpan(span)
        result.setSpan(span.decoded(), start, end, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
    }
    return result
}
