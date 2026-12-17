package com.nore07.quietreader

import android.app.Activity
import android.app.Instrumentation
import android.content.Intent
import android.net.Uri
import androidx.compose.ui.test.*
import androidx.core.content.FileProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.runner.intent.IntentStubberRegistry
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.concurrent.atomic.AtomicInteger

/** Stub the system chooser only. Exercise real content URIs, result callbacks and the QA database. */
@RunWith(AndroidJUnit4::class)
class PickerFlowTest : ReaderDriver() {
    private fun importButton() = ui.onNode(hasText("导入书籍") or hasContentDescription("导入书籍"))
    private fun settings() = ui.onNodeWithContentDescription("设置").performClick()

    @Test fun cancellationPrivateCopyExportAndTwoStepRestore() {
        val app = ui.activity.application as QuietApplication
        check(app.packageName.endsWith(".qa"))
        val dir = File(app.cacheDir, "picker").apply { mkdirs() }
        val source = File(dir, "云水集.txt")
        val backup = File(dir, "records.json")
        val content = "第一章 江上\n别来无恙。\n第二章 新雪\n半夜，窗外下了第一场雪。"
        source.writeText(content)
        backup.writeText("x".repeat(80_000))
        fun uri(file: File): Uri = FileProvider.getUriForFile(app, app.packageName + ".fixtures", file)
        val responses = listOf(
            Intent.ACTION_OPEN_DOCUMENT to null,
            Intent.ACTION_OPEN_DOCUMENT to uri(source),
            Intent.ACTION_CREATE_DOCUMENT to uri(backup),
            Intent.ACTION_OPEN_DOCUMENT to uri(backup)
        )
        val calls = AtomicInteger()
        val before = app.database.books().records()
        IntentStubberRegistry.load { request ->
            val (action, result) = responses[calls.getAndIncrement()]
            assertEquals(action, request.action)
            if (action == Intent.ACTION_CREATE_DOCUMENT) {
                assertEquals("application/json", request.type)
                assertTrue(request.getStringExtra(Intent.EXTRA_TITLE)?.endsWith(".json") == true)
            } else {
                assertEquals("*/*", request.type)
            }
            if (result == null) Instrumentation.ActivityResult(Activity.RESULT_CANCELED, null)
            else Instrumentation.ActivityResult(Activity.RESULT_OK, Intent().setData(result))
        }
        try {
            importButton().performClick()
            waitFor { calls.get() == 1 && !model.working && model.active == null }
            assertEquals(before, app.database.books().records())
            importButton().performClick()
            waitFor { !model.working && model.active != null }
            val anchor = Position(1, 3)
            val id = ui.runOnIdle {
                assertEquals("云水集", model.active!!.book.title)
                model.jump(anchor)
                model.changeStyle(Appearance(Paper.Night, 21))
                model.active!!.book.id.also { model.closeBook() }
            }
            assertTrue(source.delete())
            settings()
            click("导出备份")
            waitFor { !model.working && model.panel == null && calls.get() == 3 }
            val saved = backup.readText()
            assertTrue(saved.contains("quietreader.offline"))
            assertFalse(saved.endsWith("x") || saved.contains("云水集") || saved.contains("一场雪"))
            ui.runOnIdle { model.open(id) }
            waitFor { model.position == anchor && page()?.text?.contains("第一场雪") == true }
            ui.runOnIdle {
                model.jump(Position())
                model.changeStyle(Appearance())
                model.closeBook()
            }
            settings()
            click("恢复备份")
            waitFor { !model.working && model.panel == Panel.Restore }
            val restore = ui.onNodeWithText("恢复匹配的阅读记录")
            restore.performScrollTo().performClick()
            click("取消")
            ui.runOnIdle { assertEquals(Appearance(), model.appearance) }
            assertEquals(0, app.database.books().find(id)!!.chapter)
            restore.performClick()
            click("确认恢复")
            waitFor { !model.working && model.panel == null }
            ui.runOnIdle {
                assertEquals(Appearance(Paper.Night, 21), model.appearance)
                model.open(id)
            }
            waitFor { !model.working && model.position == anchor && page()?.text?.contains("第一场雪") == true }
            assertEquals(responses.size, calls.get())
            ui.runOnIdle { model.closeBook() }
        } finally {
            IntentStubberRegistry.reset()
            source.delete()
            backup.delete()
        }
    }
}
