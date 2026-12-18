package com.nore07.quietreader

import android.provider.DocumentsContract
import androidx.compose.ui.test.*
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.nore07.quietreader.TreeFixtures.Entry
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ScanShelfFlowTest : ReaderDriver() {
    private val scan get() = ui.activity.scan

    @Test fun differentNamesAndFoldersHideOnlyActiveCopiesAndReviewRemovesNewCopies() {
        val app = ui.activity.application as QuietApplication
        check(app.packageName.endsWith(".qa"))
        ui.runOnIdle {
            assertSame(app, model.getApplication<QuietApplication>())
            assertSame(app, scan.getApplication<QuietApplication>())
        }
        val marker = System.nanoTime().toString()
        fun text(prefix: String) = (prefix + marker + "窗前有月，舟行千里。".repeat(93)).toByteArray()
        val first = text("初版")
        val revised = text("修订")
        val removed = text("旧藏")
        assertEquals(first.size, revised.size)
        val shelf = runBlocking(app.io) {
            val active = app.library.importBook("江上行.txt", first.inputStream()).book
            app.database.books().put(active.copy(title = "我的自定义书名", progress = .42f))
            val old = app.library.importBook("旧藏.txt", removed.inputStream()).book
            app.database.books().put(old.copy(removed = true))
            app.database.books().records()
        }
        val root = DocumentsContract.buildTreeDocumentUri(app.packageName + ".scanfixtures", "shelf")
        TreeFixtures.entries = listOf(
            Entry("shelf", "", "本机"), Entry("wx", "shelf", "微信"), Entry("books", "shelf", "电子书"),
            Entry("copy", "wx", "《渡口来信》.txt", first),
            Entry("renamed", "books", "下载后改了名.txt", first),
            Entry("edition", "books", "江上行.txt", revised),
            Entry("second", "wx", "江上行（副本）.txt", revised),
            Entry("restored", "books", "《旧藏》.txt", removed),
            Entry("other", "wx", "《远山》.txt", text("不同长度的文件"))
        )
        val initialStyle = ui.runOnIdle { model.appearance }
        TreeFixtures.opened.clear()
        fun listed() = ui.runOnIdle { scan.report.files.map { it.file.name }.toSet() }
        try {
            ui.runOnIdle { model.changeStyle(Appearance(Paper.Night)); scan.show() }
            waitFor { !scan.loading }
            assertTrue("Filtering should be on by default", ui.runOnIdle { scan.hideShelved })
            ui.capture("night-setup")
            ui.runOnIdle { scan.addFolder(root, true) }
            waitFor { scan.stage == ScanStage.Results }
            val initial = ui.runOnIdle { scan.report }
            assertTrue(initial.unverified.isEmpty())
            assertEquals(2, initial.hidden)
            assertEquals(setOf("江上行.txt", "江上行（副本）.txt", "《旧藏》.txt", "《远山》.txt"), listed())
            assertFalse("Unrelated lengths must not be opened", "other" in TreeFixtures.opened)
            assertEquals(shelf, runBlocking(app.io) { app.database.books().records() })
            assertTrue(ui.runOnIdle { scan.selected.isEmpty() })
            ui.onNodeWithText("已隐藏 2 个已入架文件").assertIsDisplayed()
            ui.onNodeWithTag("scanResults").performScrollToNode(hasText("江上行.txt"))
            ui.onNodeWithText("江上行.txt").performClick()
            ui.capture("night-filtered")
            ui.onNodeWithTag("scanAdd").performClick()
            click("确认加入")
            waitFor { scan.stage == ScanStage.Summary }
            assertEquals(1, ui.runOnIdle { scan.batch.added })
            click("继续挑选")
            waitFor { scan.stage == ScanStage.Results }
            assertEquals(setOf("《旧藏》.txt", "《远山》.txt"), listed())
            assertTrue(ui.runOnIdle { scan.selected.isEmpty() })
            ui.onNodeWithText("已隐藏 4 个已入架文件").assertIsDisplayed()
            click("重新扫描")
            TreeFixtures.entries = TreeFixtures.entries.filterNot { it.id in setOf("restored", "other") }
            click("开始扫描")
            waitFor { scan.stage == ScanStage.Results }
            assertTrue(listed().isEmpty())
            ui.onNodeWithText("找到的书都已在书架").assertIsDisplayed()
            ui.onNodeWithTag("scanAdd").assertDoesNotExist()
            val after = runBlocking(app.io) { app.database.books().records() }
            assertEquals(shelf.size + 1, after.size)
            assertTrue(after.containsAll(shelf))
            ui.capture("night-all-hidden")
        } finally {
            ui.runOnIdle { model.changeStyle(initialStyle); scan.leave(true) }
            TreeFixtures.entries = emptyList()
            TreeFixtures.opened.clear()
        }
    }
}
