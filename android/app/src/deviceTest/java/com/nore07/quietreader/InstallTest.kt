package com.nore07.quietreader

import android.database.sqlite.SQLiteDatabase
import android.os.Bundle
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

/** Run as the first instrumented class after upgrade or clean QA installation. */
@RunWith(AndroidJUnit4::class)
class InstallTest {
    @Test fun checkDatabaseOnFirstOpen() {
        val app = ApplicationProvider.getApplicationContext<QuietApplication>()
        check(app.packageName.endsWith(".qa"))
        val args = InstrumentationRegistry.getArguments()
        val upgrade = args.getString("upgrade") == "true"
        val fresh = args.getString("fresh") == "true"
        val file = app.getDatabasePath("quietreader.db")
        if (fresh) assertFalse(file.exists())
        if (upgrade) {
            val version = SQLiteDatabase.openDatabase(file.path, null, SQLiteDatabase.OPEN_READONLY).use { it.version }
            assertEquals(4, version)
        }
        val db = app.database
        val list = db.books().records()
        assertEquals(5, db.openHelper.readableDatabase.version)
        if (fresh) assertTrue(list.isEmpty())
        if (upgrade) {
            val pdf = list.first { it.title == "原页" }
            assertEquals(11, pdf.chapter)
            val note = db.notes().list(pdf.id).first { it.note == "影印页复查" }
            assertEquals(11, note.chapter)
            val text = list.first { it.title == "同一人" }
            val term = db.terms().list(text.id).single()
            assertEquals("陆舟", term.name)
            assertEquals("新的说明", term.note)
            assertEquals(listOf("阿舟", "小舟"), term.aliases)
            assertTrue(app.library.file(pdf.id).isFile && app.library.file(text.id).isFile)
            assertEquals(Position(11), pdf.positionIn(app.library.load(pdf.id).doc))
        }
        InstrumentationRegistry.getInstrumentation().sendStatus(0, Bundle().apply {
            putString("stream", "\ninstall check, upgrade=$upgrade, fresh=$fresh, books=" + list.size + ", schema=5\n")
        })
    }
}
