package com.nore07.quietreader

import android.app.ActivityManager
import android.content.Context
import android.graphics.Bitmap
import android.os.CancellationSignal
import android.os.ParcelFileDescriptor
import android.system.Os
import android.system.OsConstants
import android.system.StructPollfd
import android.util.LruCache
import java.io.File
import java.io.IOException
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** Serialize preview work and cache both hits and misses for this scan only. */
class ScanCovers(private val context: Context) {
    private val storage = ScanStorage(context)
    private val gate = Mutex()
    private data class Preview(val image: Bitmap?)
    private val limit = if (context.getSystemService(ActivityManager::class.java)?.isLowRamDevice == true)
        2 * 1024 * 1024 else 4 * 1024 * 1024
    private val cache = object : LruCache<FoundBook, Preview>(limit) {
        override fun sizeOf(key: FoundBook, value: Preview) = maxOf(4096, value.image?.allocationByteCount ?: 0)
    }

    private var generation = 0L

    fun clear() = synchronized(cache) {
        generation++
        cache.evictAll()
    }

    suspend fun load(book: FoundBook): Bitmap? {
        if (book.blocked != null) return null
        val source = if (book.format == ScanFormat.TXT) book.companionImage ?: return null else book.file
        val scan = synchronized(cache) {
            cache.get(book)?.let { return it.image }
            generation
        }
        return withContext(Dispatchers.IO) {
            gate.withLock {
                synchronized(cache) {
                    if (scan != generation) return@withLock null
                    cache.get(book)?.let { return@withLock it.image }
                }
                currentCoroutineContext().ensureActive()
                val result = try {
                    withTimeoutOrNull(10_000) { open(source).use { preview(it, book.format) } }
                } catch (cancelled: CancellationException) { throw cancelled }
                catch (_: Exception) { null }
                currentCoroutineContext().ensureActive()
                synchronized(cache) {
                    if (scan != generation) return@withLock null
                    cache.put(book, Preview(result))
                    result
                }
            }
        }
    }

    private suspend fun open(file: ScanFile): ParcelFileDescriptor = suspendCancellableCoroutine { continuation ->
        val signal = CancellationSignal()
        continuation.invokeOnCancellation { signal.cancel() }
        try {
            val descriptor = storage.previewDescriptor(file, signal)
            continuation.resume(descriptor) { _, handle, _ -> handle.close() }
        } catch (error: Exception) { continuation.resumeWithException(error) }
    }

    private suspend fun preview(source: ParcelFileDescriptor, format: ScanFormat): Bitmap? {
        val size = source.statSize
        val max = if (format == ScanFormat.TXT) EpubImages.MAX_THUMB_SOURCE else format.limit.toLong()
        if (size == 0L || size > max) return null
        if (size > 0) {
            when (format) {
                ScanFormat.PDF -> return firstPage(source)
                ScanFormat.TXT -> return EpubImages.thumbnail(source.fileDescriptor)
                ScanFormat.EPUB -> {
                    // ZipFile needs a path. Keep this descriptor open until the archive is closed.
                    val path = File("/proc/self/fd/" + source.fd)
                    if (path.isFile && path.canRead()) return EpubBook.preview(path)
                }
            }
        }
        // Some providers expose a pipe or a descriptor which cannot be reopened by path.
        // Limit the temporary data, use no original filenames and never add it to the library.
        val temporary = File.createTempFile("scan-preview-", ".tmp", context.cacheDir)
        try {
            ParcelFileDescriptor.AutoCloseInputStream(source).use { input ->
                temporary.outputStream().use { output ->
                    val buffer = ByteArray(64 * 1024)
                    // Reading an idle pipe blocks even after its row is gone. Poll before each
                    // read so a stalled provider cannot hold the preview queue indefinitely.
                    val ready = arrayOf(StructPollfd().apply {
                        fd = source.fileDescriptor
                        events = OsConstants.POLLIN.toShort()
                    })
                    var count = 0L
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        if (Os.poll(ready, 100) == 0) continue
                        val n = input.read(buffer)
                        if (n < 0) break
                        count += n
                        if (count > max) throw IOException()
                        output.write(buffer, 0, n)
                    }
                }
            }
            return when (format) {
                ScanFormat.EPUB -> EpubBook.preview(temporary)
                ScanFormat.PDF -> ParcelFileDescriptor.open(temporary, ParcelFileDescriptor.MODE_READ_ONLY).use {
                    firstPage(it)
                }
                ScanFormat.TXT -> temporary.inputStream().use { EpubImages.thumbnail(it.fd) }
            }
        } finally { temporary.delete() }
    }

    private suspend fun firstPage(source: ParcelFileDescriptor): Bitmap? {
        val header = ByteArray(1024)
        val bytes = Os.pread(source.fileDescriptor, header, 0, header.size, 0)
        if (bytes <= 0 || !String(header, 0, bytes, Charsets.ISO_8859_1).contains("%PDF-")) return null
        return pdfThumbnail(context, source)
    }
}
