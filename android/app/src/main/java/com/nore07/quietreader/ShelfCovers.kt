package com.nore07.quietreader

import android.app.ActivityManager
import android.graphics.Bitmap
import android.os.ParcelFileDescriptor
import android.util.AtomicFile
import android.util.LruCache
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** After import, covers are read exclusively from app-private copies. */
internal class ShelfCovers(private val app: QuietApplication) {
    private val lowRam = app.getSystemService(ActivityManager::class.java)?.isLowRamDevice == true
    private val thumbnails = object : LruCache<String, Bitmap>((if (lowRam) 1 else 3) * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap) = value.allocationByteCount
    }
    private val pdfGate = Mutex()

    fun clear() = thumbnails.evictAll()

    // The library validates the content ID before it becomes a filename.
    private fun sidecar(source: File) = File(File(app.filesDir, "shelf-art"), source.name + ".png")

    suspend fun load(book: Book): Bitmap? = withContext(Dispatchers.IO) {
        try {
            val source = app.library.file(book.id)
            if (!source.isFile) return@withContext null
            thumbnails.get(book.id)?.let { return@withContext it }
            when (book.format) {
                "EPUB" -> if (book.cover.isBlank()) null else EpubImages.decode(source, book.cover, 320, 460)
                "PDF" -> pdfGate.withLock {
                    thumbnails.get(book.id) ?: ParcelFileDescriptor.open(source, ParcelFileDescriptor.MODE_READ_ONLY).use {
                        pdfThumbnail(app, it)?.also { image -> thumbnails.put(book.id, image) }
                    }
                }
                "TXT" -> sidecar(source).takeIf { it.isFile }?.inputStream()?.use {
                    EpubImages.thumbnail(it.fd)?.also { image -> thumbnails.put(book.id, image) }
                }
                else -> null
            }
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) { null }
    }

    /** Only after the extra import checkbox is selected. Never persist the source path or original image. */
    suspend fun keepTextCover(id: String, image: Bitmap?): Boolean = withContext(app.io) {
        try {
            val target = sidecar(app.library.file(id))
            if (target.isFile) return@withContext true
            if (image == null || image.width > EpubImages.THUMB_WIDTH || image.height > EpubImages.THUMB_HEIGHT)
                return@withContext false
            val file = AtomicFile(target)
            val output = file.startWrite()
            try {
                check(image.compress(Bitmap.CompressFormat.PNG, 100, output))
                file.finishWrite(output)
            } catch (e: Exception) {
                file.failWrite(output)
                throw e
            }
            target.isFile
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) { false }
    }
}
