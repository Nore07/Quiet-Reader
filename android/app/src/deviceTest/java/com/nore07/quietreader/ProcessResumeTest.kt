package com.nore07.quietreader

import android.content.Context
import android.os.Bundle
import android.os.Process
import android.os.SystemClock
import androidx.compose.ui.test.*
import androidx.lifecycle.Lifecycle
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

/** Pass -e phase save and then -e phase resume in a separate instrumentation process. */
@RunWith(AndroidJUnit4::class)
class ProcessResumeTest : ReaderDriver() {
    @Test fun backgroundAndContinueAtSavedPosition() {
        val app = ui.activity.application as QuietApplication
        val pref = app.getSharedPreferences("qa-background", Context.MODE_PRIVATE)
        val phase = InstrumentationRegistry.getArguments().getString("phase")
        val started = SystemClock.elapsedRealtime()
        fun report(stage: String) {
            if (phase == null) return
            InstrumentationRegistry.getInstrumentation().sendStatus(0, Bundle().apply {
                putString("stream", "\n$stage after " + (SystemClock.elapsedRealtime() - started) + " ms\n")
            })
        }
        val spot = Position(1, 9)
        val style = Appearance(Paper.Night, 22, BookFont.Serif)
        if (phase != "resume") {
            val content = "第一章 走过桥头\n风吹过山谷。\n第二章 秋分\n清早，木桥上有了霜。"
            openFixture("桥头.txt", content.toByteArray())
            val id = ui.runOnIdle {
                model.changeStyle(style)
                model.jump(spot)
                model.active!!.book.id
            }
            waitFor { page()?.text?.contains("木桥上有了霜") == true }
            assertTrue(pref.edit().putString("id", id).putLong("start", Process.getStartElapsedRealtime()).commit())
            report("prepared")
            ui.activityRule.scenario.moveToState(Lifecycle.State.CREATED)
            report("stopped")
            val stored = runBlocking {
                withContext(app.io) {
                    val book = app.library.load(id)
                    book.book.positionIn(book.doc) to app.database.styles().get()?.appearance()
                }
            }
            assertEquals(spot to style, stored)
            report("records on disk")
            ui.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
            if (phase == "save") return
            ui.runOnIdle { model.closeBook() }
        } else {
            assertNotEquals(pref.getLong("start", -1), Process.getStartElapsedRealtime())
        }
        click("继续阅读")
        waitFor { !model.working && page()?.text?.contains("木桥上有了霜") == true }
        report("continued at saved quote")
        ui.runOnIdle {
            assertEquals(pref.getString("id", null), model.active!!.book.id)
            assertEquals(spot, model.position)
            assertEquals(style, model.appearance)
            model.closeBook()
            model.changeStyle(Appearance())
        }
    }
}
