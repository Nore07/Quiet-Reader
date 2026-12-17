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
class TermStoreTest {
    @Test fun rollBackEveryCopyOnWriteFailureThenSkipConflictsAndKeepIndependentCopies() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        check(ctx.packageName.endsWith(".qa"))
        val dir = Files.createTempDirectory(ctx.cacheDir.toPath(), "terms").toFile()
        val db = Room.inMemoryDatabaseBuilder(ctx, ReaderDatabase::class.java).allowMainThreadQueries().build()
        try {
            val lib = Library(dir, db)
            val a = lib.importBook("上卷.txt", "前传".byteInputStream()).book.id
            val b = lib.importBook("续集.txt", "后传".byteInputStream()).book.id
            val one = lib.saveTerm(Term(a, "陆行舟", "船夫", listOf("小舟")))
            val two = lib.saveTerm(Term(a, "白帆", aliases = listOf("Luke")))
            val three = lib.saveTerm(Term(a, "渡口"))
            val original = listOf(one, two, three)
            val local = lib.saveTerm(Term(b, "商人", aliases = listOf("luke")))
            assertThrows(IllegalArgumentException::class.java) { lib.saveTerm(Term(a, "阿乐", aliases = listOf("LUKE"))) }
            val conn = db.openHelper.writableDatabase
            conn.execSQL("CREATE TRIGGER fail_copy BEFORE INSERT ON terms WHEN NEW.name='渡口' " +
                "BEGIN SELECT RAISE(ABORT,'simulated'); END")
            assertThrows(Exception::class.java) { lib.inherit(a, b, original) }
            assertEquals(listOf(local), db.terms().list(b))
            conn.execSQL("DROP TRIGGER fail_copy")
            val results = lib.inherit(a, b, original)
            assertEquals(2, results.accepted.size)
            assertEquals(listOf(two), results.skipped)
            val copied = db.terms().list(b).single { it.name == one.name }
            assertNotEquals(one.id, copied.id)
            assertEquals(one.aliases, copied.aliases)
            val newValue = lib.saveTerm(copied.copy(name = "陆舟", note = "船主"), copied)
            assertThrows(IllegalArgumentException::class.java) { lib.saveTerm(copied, copied) }
            assertEquals(one, db.terms().list(a).single { it.name == one.name })
            assertEquals(newValue, db.terms().list(b).single { it.id == copied.id })
            lib.dropTerm(newValue)
            assertEquals(2, db.terms().list(b).size)
            assertEquals(3, db.terms().list(a).size)
        } finally {
            db.close()
            dir.deleteRecursively()
        }
    }
}
