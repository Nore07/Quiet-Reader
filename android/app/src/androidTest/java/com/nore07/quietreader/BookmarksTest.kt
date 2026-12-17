package com.nore07.quietreader

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.nio.file.Files

@RunWith(AndroidJUnit4::class)
class BookmarksTest {
    @Test fun renameRemoveReimportAndEditRetainOnlyTheIntendedBook() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        check(ctx.packageName.endsWith(".qa"))
        val root = Files.createTempDirectory(ctx.cacheDir.toPath(), "notes").toFile()
        val db = Room.inMemoryDatabaseBuilder(ctx, ReaderDatabase::class.java).allowMainThreadQueries().build()
        try {
            val lib = Library(root, db)
            val bytes = EpubFixture.create(3)
            val book = lib.importBook("a.epub", bytes.inputStream())
            val other = lib.importBook("a.epub", EpubFixture.create(2).inputStream())
            val second = Position(0, book.doc.chapters[0].text.lastIndexOf(EpubFixture.sentence))
            val note = Bookmark.at(book, second)
            lib.putBookmark(note)
            assertTrue(db.notes().list(book.book.id).single().excerpt.startsWith(EpubFixture.sentence))
            lib.putBookmark(note.copy(note = "第二处"))
            lib.editBook(book.book.id, "下册", "小说", false)
            val history = JumpHistory().push(Position(0, 2)).push(second)
            lib.saveHistory(book.book.id, history)
            assertEquals(history, lib.history(book.book.id))
            assertTrue(lib.history(other.book.id).back.isEmpty())
            lib.editBook(book.book.id, "下册", "小说", true)
            assertTrue(db.books().find(book.book.id)!!.removed)
            assertTrue(db.notes().list(other.book.id).isEmpty())
            val reimported = lib.importBook("b.epub", bytes.inputStream())
            assertEquals("下册", reimported.book.title)
            assertEquals("小说", reimported.book.category)
            assertFalse(reimported.book.removed)
            val mark = db.notes().list(reimported.book.id).single()
            assertEquals(second, mark.positionIn(reimported.doc))
            assertEquals("第二处", mark.note)
            db.notes().delete(other.book.id, mark.id)
            assertEquals(mark, db.notes().list(book.book.id).single())
            db.notes().delete(book.book.id, mark.id)
            assertTrue(db.notes().list(book.book.id).isEmpty())
        } finally {
            db.close()
            root.deleteRecursively()
        }
    }
}
