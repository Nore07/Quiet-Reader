package com.nore07.quietreader

import android.system.ErrnoException
import android.system.OsConstants
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest

data class Loaded(val book: Book, val doc: Document, val source: File, val duplicate: Boolean = false)

/** Shared by import and scanning. The ID uses the original bytes, independent of name and metadata. */
internal fun MessageDigest.bookId(): String = digest().joinToString("") { "%02x".format(it.toInt() and 255) }

/** Blocking library operations run on the model's serial I/O dispatcher. */
class Library(
    private val directory: File,
    val db: ReaderDatabase,
    private val createOutput: (File) -> FileOutputStream = { it.outputStream() }
) {
    companion object {
        const val MAX_BYTES = 24 * 1024 * 1024
        const val MAX_PDF_BYTES = 128 * 1024 * 1024
        private val validId = Regex("[a-f0-9]{64}")
    }

    init {
        check(directory.isDirectory || directory.mkdirs()) { "无法创建本地书架" }
        directory.listFiles()?.filter { it.name.startsWith(".import-") && it.extension == "part" }
            ?.forEach { it.delete() }
    }

    fun file(id: String): File {
        require(validId.matches(id)) { "书籍标识无效" }
        return File(directory, id)
    }

    /** Read only local file sizes. If a private copy is missing, allow the original to repair it. */
    internal fun shelfFiles(): Map<String, Long> = buildMap {
        for (id in db.books().activeIds()) {
            if (!validId.matches(id)) continue
            val local = file(id)
            if (local.isFile) local.length().takeIf { it > 0L }?.let { put(id, it) }
        }
    }

    fun importBook(
        label: String, input: InputStream, encoding: String = "auto", initialCategory: String = ""
    ): Loaded = input.use { source ->
        val tmp = File.createTempFile(".import-", ".part", directory)
        try {
            val md = MessageDigest.getInstance("SHA-256")
            val isPdf = label.endsWith(".pdf", ignoreCase = true)
            createOutput(tmp).use { out ->
                val block = ByteArray(64 * 1024)
                var size = 0L
                while (true) {
                    val n = source.read(block)
                    if (n < 0) break
                    size += n
                    if (isPdf) require(size <= MAX_PDF_BYTES) { "PDF 超过 128 MiB，请分卷阅读" }
                    else require(size <= MAX_BYTES) { "TXT 和 EPUB 单本最多 24 MiB" }
                    md.update(block, 0, n)
                    out.write(block, 0, n)
                }
                out.fd.sync()
            }
            val id = md.bookId()
            val prior = db.books().find(id)
            val format = prior?.format ?: label.substringAfterLast('.', "txt").uppercase()
            val doc = parse(tmp, format, prior?.encoding ?: encoding)
            val title = doc.title.ifBlank { label.substringBeforeLast('.').trim().ifBlank { "未命名书籍" } }
            val record = prior?.copy(removed = false) ?: Book(
                id, title.take(200), format, doc.author, doc.encoding, chapterTitle = doc.chapters.first().title,
                resource = doc.chapters.first().resource, cover = doc.cover, category = initialCategory.take(32)
            )
            val target = file(id)
            val replacing = target.isFile
            Files.move(tmp.toPath(), target.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
            try {
                db.books().put(record)
            } catch (failure: Exception) {
                if (!replacing) target.delete()
                throw failure
            }
            Loaded(record, doc, target, prior != null && !prior.removed)
        } catch (error: IOException) {
            // Free space can change between a preflight and the actual write or fsync.
            if (generateSequence<Throwable>(error) { it.cause }.take(8)
                    .any { it is ErrnoException && it.errno == OsConstants.ENOSPC }) {
                throw IllegalArgumentException("手机存储空间不足，未导入这本书", error)
            }
            throw error
        } finally {
            tmp.delete()
        }
    }

    internal fun parse(source: File, format: String, encoding: String): Document {
        require(source.isFile) { "找不到本地副本，请重新导入原书" }
        return when (format) {
            "TXT" -> TextBook.decode(source.readBytes(), encoding)
            "EPUB" -> EpubBook.read(source)
            "PDF" -> PdfBook.read(source)
            else -> throw IllegalArgumentException("请选择 TXT、EPUB 或 PDF 文件")
        }
    }

    fun load(id: String): Loaded {
        val book = requireNotNull(db.books().find(id)) { "找不到这本书" }
        return Loaded(book, parse(file(id), book.format, book.encoding), file(id))
    }

    fun changeEncoding(id: String, encoding: String): Loaded {
        val book = requireNotNull(db.books().find(id))
        require(book.format == "TXT")
        val doc = parse(file(id), book.format, encoding)
        val updated = if (book.encoding == doc.encoding) book else book.copy(
            encoding = doc.encoding, chapter = 0, offset = 0,
            chapterTitle = doc.chapters.first().title, progress = 0f, quote = ""
        )
        db.books().put(updated)
        return Loaded(updated, doc, file(id))
    }

    fun save(id: String, doc: Document, position: Position, lastPage: Boolean = false) {
        val p = doc.clamp(position)
        val chapter = doc.chapters[p.chapter]
        db.books().savePosition(id, p.chapter, p.offset, doc.quoteAt(p), chapter.resource,
            chapter.title, doc.totalProgress(p, lastPage), System.currentTimeMillis())
    }
}
