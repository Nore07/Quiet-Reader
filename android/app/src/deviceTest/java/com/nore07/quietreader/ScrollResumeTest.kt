package com.nore07.quietreader

import android.content.Context
import android.os.Process
import androidx.compose.ui.test.*
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

/** Run separately with -e phase save and -e phase resume to validate an actual process replacement. */
@RunWith(AndroidJUnit4::class)
class ScrollResumeTest : ReaderDriver() {
    @Test fun continuesAtVisibleLineAcrossReopenAndProcessReplacement() {
        val app = ui.activity.application as QuietApplication
        val prefs = app.getSharedPreferences("qa-scroll-anchor", Context.MODE_PRIVATE)
        val phase = InstrumentationRegistry.getArguments().getString("phase")
        try {
            if (phase != "resume") {
                val text = "第一章 风起\n" + (1..380).joinToString("\n") { n ->
                    "第" + n + "天。山坡上长着一片松林，风吹过时，树叶像潮水一样响。"
                }
                openFixture("松涛.txt", text.toByteArray())
                ui.runOnIdle { model.chooseReadingMode(ReadingMode.Scroll) }
                waitFor { page() != null }
                repeat(3) {
                    ui.onNodeWithTag("readerPage").performTouchInput { swipeUp(durationMillis = 450) }
                    ui.waitForIdle()
                }
                val anchor = ui.runOnIdle { model.position }
                assertTrue(anchor.offset > 0)
                val id = ui.runOnIdle { model.active!!.book.id.also { model.closeBook() } }
                ui.waitUntil(5000) { app.database.books().find(id)?.offset == anchor.offset }
                assertTrue(prefs.edit().putString("id", id).putInt("offset", anchor.offset)
                    .putLong("process", Process.getStartElapsedRealtime()).commit())
                if (phase == "save") return
            } else {
                assertNotEquals(prefs.getLong("process", -1), Process.getStartElapsedRealtime())
            }
            click("继续阅读")
            waitFor { model.active != null && page() != null }
            val target = ui.runOnIdle {
                assertEquals(ReadingMode.Scroll, model.readingMode)
                assertEquals(prefs.getString("id", null), model.active!!.book.id)
                assertEquals(prefs.getInt("offset", -1), model.position.offset)
                val blocks = flowBlocks(model.active!!.doc)
                blocks[blocks.indexFor(model.position)]
            }
            ui.onNodeWithTag("scroll-block-0-" + target.start).assertIsDisplayed()
            ui.runOnIdle { model.closeBook() }
        } finally {
            if (phase != "save") ui.runOnIdle { model.chooseReadingMode(ReadingMode.Curl) }
        }
    }
}
