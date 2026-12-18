package com.nore07.quietreader

import android.content.Context
import android.system.ErrnoException
import android.system.OsConstants
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.nio.file.Files

@RunWith(AndroidJUnit4::class)
class LibraryTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private lateinit var db: ReaderDatabase
    private lateinit var library: Library
    private lateinit var directory: File

    @Before fun start() {
        check(context.packageName.endsWith(".qa"))
        directory = Files.createTempDirectory(context.cacheDir.toPath(), "library").toFile()
        // Robolectric dispatches this synchronous fixture on its main thread.
        db = Room.inMemoryDatabaseBuilder(context, ReaderDatabase::class.java).allowMainThreadQueries().build()
        library = Library(directory, db)
    }

    @After fun cleanup() {
        db.close()
        directory.deleteRecursively()
    }

    @Test fun suggestedCategoryOnlyAppliesToNewBooksAndDoesNotOpenThem() {
        val bytes = "原有内容不会因为再次找到而改变".toByteArray()
        val fresh = library.importBook("旧事.txt", bytes.inputStream(), initialCategory = "微信")
        assertEquals("微信", fresh.book.category)
        assertEquals(0L, fresh.book.opened)
        val edited = fresh.book.copy(category = "待读", offset = 2, opened = 1234)
        db.books().put(edited)
        val duplicate = library.importBook("同一篇.txt", bytes.inputStream(), initialCategory = "网盘")
        assertTrue(duplicate.duplicate)
        assertEquals(edited, duplicate.book)
        db.books().put(edited.copy(removed = true))
        val restored = library.importBook("重读.txt", bytes.inputStream(), initialCategory = "QQ")
        assertFalse(restored.duplicate)
        assertEquals(edited, restored.book)
    }

    @Test fun shelfComparisonIncludesOnlyActiveBooksWithALocalCopy() {
        val bytes = "同名书保留修订版".toByteArray()
        val book = library.importBook("原件.txt", bytes.inputStream()).book
        db.books().put(book.copy(id = "a".repeat(64))) // A record without a file can be repaired by re-import.
        assertEquals(mapOf(book.id to bytes.size.toLong()), library.shelfFiles())
        db.books().put(book.copy(removed = true))
        assertTrue(library.shelfFiles().isEmpty())
    }

    @Test fun duplicatesKeepProgressAndNamesDoNotConflateBooks() {
        val bytes = "第一章 甲\n正文\n第二章 乙\n短句".toByteArray()
        val first = library.importBook("相同.txt", bytes.inputStream())
        assertFalse(first.duplicate)
        library.save(first.book.id, first.doc, Position(1, 0))
        val again = library.importBook("另一个名字.txt", bytes.inputStream())
        assertTrue(again.duplicate)
        val other = library.importBook("相同.txt", "不同的内容".byteInputStream())
        assertNotEquals(first.book.id, other.book.id)
        assertEquals(1, library.load(first.book.id).book.chapter)
        assertEquals(0, library.load(other.book.id).book.chapter)
        assertEquals(2, db.books().records().size)
        assertEquals(2, directory.listFiles()!!.count { it.isFile })
    }

    @Test fun failedImportsLeaveNoShelfOrPartialFile() {
        val broken = object : InputStream() {
            var n = 0
            override fun read(): Int = if (n++ < 40) 65 else throw IOException("读入中断")
        }
        assertThrows(IOException::class.java) { library.importBook("broken.txt", broken) }
        assertThrows(IllegalArgumentException::class.java) { library.importBook("empty.txt", " ".byteInputStream()) }
        assertTrue(db.books().records().isEmpty())
        assertTrue(directory.listFiles()!!.isEmpty())
    }

    @Test fun insufficientSpaceDuringCopyPreservesExistingBookAndRemovesPartialData() {
        val loaded = library.importBook("留在原处.txt", "这是原文".byteInputStream())
        library.save(loaded.book.id, loaded.doc, Position(0, 2))
        val before = db.books().records()
        val almostFull = Library(directory, db) { temp ->
            object : FileOutputStream(temp) {
                override fun write(bytes: ByteArray, offset: Int, count: Int) {
                    if (channel.position() >= 65_536L) {
                        throw IOException(ErrnoException("write", OsConstants.ENOSPC))
                    }
                    super.write(bytes, offset, count)
                }
            }
        }
        val error = assertThrows(IllegalArgumentException::class.java) {
            almostFull.importBook("新书.txt", ByteArray(90_000) { 65 }.inputStream())
        }
        assertTrue(error.message.orEmpty().contains("空间不足"))
        assertEquals(before, db.books().records())
        assertEquals("这是原文", library.load(loaded.book.id).doc.chapters.single().text)
        assertEquals(listOf(loaded.source), directory.listFiles()!!.toList())
    }

    @Test fun manualChangeKeepsOriginalAfterFailure() {
        val first = library.importBook("旧书.txt", "小舟".toByteArray(charset("GBK")).inputStream())
        assertEquals("小舟", first.doc.chapters.single().text)
        assertThrows(IllegalArgumentException::class.java) { library.changeEncoding(first.book.id, "UTF-8") }
        assertEquals("小舟", library.load(first.book.id).doc.chapters.single().text)
    }

    @Test fun bundledBookOpensFromResources() {
        val loaded = library.importBook("渡口来信.txt", context.resources.openRawResource(R.raw.sample))
        assertEquals("渡口来信", loaded.book.title)
        assertEquals(5, loaded.doc.chapters.size)
    }
}
