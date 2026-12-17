package com.nore07.quietreader

import java.io.File
import java.io.InputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest

data class Loaded(val book: Book, val doc: Document, val duplicate: Boolean = false)

/** Blocking library operations run on the model's serial I/O dispatcher. */
class Library(private val directory: File, val db: ReaderDatabase) {
    companion object {
        const val MAX_BYTES = 24 * 1024 * 1024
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

    fun importBook(label: String, input: InputStream, encoding: String = "auto"): Loaded = input.use { source ->
        val tmp = File.createTempFile(".import-", ".part", directory)
        try {
            val md = MessageDigest.getInstance("SHA-256")
            tmp.outputStream().use { out ->
                val block = ByteArray(64 * 1024)
                var size = 0L
                while (true) {
                    val n = source.read(block)
                    if (n < 0) break
                    size += n
                    require(size <= MAX_BYTES) { "书籍过大，本版单本支持 24 MiB 以内" }
                    md.update(block, 0, n)
                    out.write(block, 0, n)
                }
                out.fd.sync()
            }
            val id = md.digest().joinToString("") { "%02x".format(it.toInt() and 255) }
            val prior = db.books().find(id)
            val format = prior?.format ?: label.substringAfterLast('.', "txt").uppercase()
            val doc = parse(tmp, format, prior?.encoding ?: encoding)
            val title = doc.title.ifBlank { label.substringBeforeLast('.').trim().ifBlank { "未命名书籍" } }
            val record = prior?.copy(removed = false) ?: Book(
                id, title.take(200), format, doc.author, doc.encoding, chapterTitle = doc.chapters.first().title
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
            Loaded(record, doc, prior != null && !prior.removed)
        } finally {
            tmp.delete()
        }
    }

    private fun parse(source: File, format: String, encoding: String): Document {
        require(source.isFile) { "找不到本地副本，请重新导入原书" }
        return when (format) {
            "TXT" -> TextBook.decode(source.readBytes(), encoding)
            else -> throw IllegalArgumentException("请选择 TXT 文件")
        }
    }

    fun load(id: String): Loaded {
        val book = requireNotNull(db.books().find(id)) { "找不到这本书" }
        return Loaded(book, parse(file(id), book.format, book.encoding))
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
        return Loaded(updated, doc)
    }

    fun save(id: String, doc: Document, position: Position, lastPage: Boolean = false) {
        val p = doc.clamp(position)
        val chapter = doc.chapters[p.chapter]
        val end = minOf(p.offset + 48, chapter.text.length).let {
            if (it < chapter.text.length && chapter.text[it].isLowSurrogate()) it - 1 else it
        }
        db.books().savePosition(id, p.chapter, p.offset, chapter.text.substring(p.offset, end),
            chapter.title, doc.totalProgress(p, lastPage), System.currentTimeMillis())
    }
}
