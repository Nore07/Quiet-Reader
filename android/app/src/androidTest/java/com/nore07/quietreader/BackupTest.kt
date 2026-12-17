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
class BackupTest {
    @Test fun roundTripOnlyMatchedBooksKeepOriginalsAndRollBackAtomically() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        check(ctx.packageName.endsWith(".qa"))
        val dir = Files.createTempDirectory(ctx.cacheDir.toPath(), "backup").toFile()
        fun newLibrary(id: String) = Library(dir.resolve(id),
            Room.inMemoryDatabaseBuilder(ctx, ReaderDatabase::class.java).allowMainThreadQueries().build())
        val old = newLibrary("old")
        val fresh = newLibrary("fresh")
        val text = "第一章 归来\n正文绝不进入备份。\n第二章 新桥\n这是另一个私密片段。"
        val lookalike = "第一章 出发\n同名但正文不同。"
        val style = Appearance(Paper.Night, 23, BookFont.Serif, 160, 3, 10, 24)
        try {
            val a = old.importBook("相同.txt", text.byteInputStream())
            val point = Position(1, 3)
            old.save(a.book.id, a.doc, point)
            old.putBookmark(Bookmark.at(a, point).copy(note = "测试笔记"))
            old.saveTerm(Term(a.book.id, "陆行舟", "船夫", listOf("小舟", "阿舟")))
            old.importBook("未导入.epub", EpubFixture.create(3).inputStream())
            val encoded = old.exportBackup(style)
            val serialized = String(encoded, Charsets.UTF_8)
            assertFalse(serialized.contains("另一个私密") || serialized.contains("正文绝不"))
            val b = fresh.importBook("相同.txt", lookalike.byteInputStream())
            fresh.saveTerm(Term(b.book.id, "保留"))
            val isolated = fresh.previewBackup(encoded.inputStream())
            assertEquals(0, isolated.matches)
            assertEquals(2, isolated.unmatched)
            val current = fresh.importBook("改过名.txt", text.byteInputStream())
            val stale = fresh.saveTerm(Term(current.book.id, "旧数据"))
            val id = current.book.id
            val before = fresh.db.books().find(id)
            val preview = fresh.previewBackup(encoded.inputStream())
            assertEquals(1, preview.matches)
            assertEquals(1, preview.unmatched)
            assertEquals(1, preview.bookmarks)
            assertEquals(1, preview.terms)
            assertEquals(1, preview.withLocalNotes)
            assertEquals(listOf(stale), fresh.db.terms().list(id))
            assertThrows(IllegalArgumentException::class.java) {
                fresh.previewBackup(encoded.copyOf(encoded.size / 2).inputStream())
            }
            assertThrows(IllegalArgumentException::class.java) {
                fresh.previewBackup(serialized.replace("船夫", "未知").byteInputStream())
            }
            val conn = fresh.db.openHelper.writableDatabase
            conn.execSQL("CREATE TRIGGER fail_import BEFORE INSERT ON terms BEGIN SELECT RAISE(ABORT,'simulated'); END")
            assertThrows(Exception::class.java) { fresh.restoreBackup(preview, true) }
            assertEquals(listOf(stale), fresh.db.terms().list(id))
            assertTrue(fresh.db.notes().list(id).isEmpty())
            assertEquals(before, fresh.db.books().find(id))
            assertNull(fresh.db.styles().get())
            conn.execSQL("DROP TRIGGER fail_import")
            fresh.restoreBackup(preview, true)
            assertEquals(style, fresh.db.styles().get()!!.appearance())
            assertEquals("改过名", fresh.db.books().find(id)!!.title)
            assertEquals(point, fresh.load(id).book.positionIn(current.doc))
            assertEquals("测试笔记", fresh.db.notes().list(id).single().note)
            assertEquals(listOf("小舟", "阿舟"), fresh.db.terms().list(id).single().aliases)
            assertEquals("保留", fresh.db.terms().list(b.book.id).single().name)
            assertEquals(text, fresh.file(id).readText())
        } finally {
            old.db.close()
            fresh.db.close()
            dir.deleteRecursively()
        }
    }
}
