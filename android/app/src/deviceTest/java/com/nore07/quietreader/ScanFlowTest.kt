package com.nore07.quietreader

import android.app.Activity
import android.app.Instrumentation
import android.content.Intent
import android.os.Build
import android.provider.DocumentsContract
import android.provider.Settings
import androidx.compose.ui.test.*
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.runner.intent.IntentStubberRegistry
import com.nore07.quietreader.TreeFixtures.Entry
import java.util.concurrent.atomic.AtomicInteger
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ScanFlowTest : ReaderDriver() {
    private val scan get() = ui.activity.scan

    private fun onList(name: String) {
        ui.onNodeWithTag("scanResults").performScrollToNode(hasText(name))
        ui.onNodeWithText(name).performClick()
    }

    @Test fun scanLocalTreeSortFilterSelectConfirmDeduplicateAndRecoverFromBadFile() {
        val app = ui.activity.application as QuietApplication
        check(app.packageName.endsWith(".qa"))
        val uri = DocumentsContract.buildTreeDocumentUri(app.packageName + ".scanfixtures", "root")
        val calls = AtomicInteger()
        val story = ("第一章 初夏\n" + "林间有风，窗前有月。".repeat(70) + System.nanoTime()).toByteArray()
        val before = app.database.books().records()
        val oldPreference = ui.runOnIdle { scan.showCovers }
        val oldFilter = ui.runOnIdle { scan.hideShelved }
        TreeFixtures.entries = listOf(
            Entry("root", "", "本机"), Entry("wx", "root", "微信"), Entry("qq", "root", "QQfile_recv"),
            Entry("down", "root", "Download"), Entry("books", "root", "电子书"),
            Entry("first", "wx", "《山海来信》全本.txt", story),
            Entry("copy", "qq", "山海来信（副本）.txt", story),
            Entry("epub", "books", "潮声入夜.epub", EpubFixture.create(2)),
            Entry("office", "down", "报销发票.pdf", byteArrayOf(1, 2)),
            Entry("other", "down", "README.txt", "不要导入".toByteArray()),
            Entry("unselected", "wx", "《风雪夜》.txt", "没有选择".toByteArray()),
            Entry("empty", "qq", "未下完.epub", byteArrayOf()),
            Entry("hidden", "wx", "旅行照片.jpg", byteArrayOf(1))
        )
        TreeFixtures.opened.clear()
        IntentStubberRegistry.load { request ->
            assertEquals(Intent.ACTION_OPEN_DOCUMENT_TREE, request.action)
            assertTrue(request.getBooleanExtra(Intent.EXTRA_LOCAL_ONLY, false))
            assertEquals(0, request.flags and Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
            if (calls.incrementAndGet() == 1) Instrumentation.ActivityResult(Activity.RESULT_CANCELED, null)
            else Instrumentation.ActivityResult(Activity.RESULT_OK, Intent().setData(uri))
        }
        try {
            click("扫描找书")
            waitFor { !scan.loading }
            if (oldFilter) ui.onNodeWithText("隐藏已入架的书").performScrollTo().performClick()
            assertFalse(ui.runOnIdle { scan.hideShelved })
            if (oldPreference) ui.onNodeWithText("显示封面").performScrollTo().performClick()
            assertFalse(ui.runOnIdle { scan.showCovers })
            ui.capture("scan-setup")
            click("添加文件夹")
            waitFor { calls.get() == 1 && scan.stage == ScanStage.Setup }
            assertTrue(ui.runOnIdle { scan.folders.isEmpty() })
            click("添加文件夹")
            waitFor { scan.folders.size == 1 && !scan.loading }
            click("EPUB")
            click("开始扫描")
            waitFor { scan.stage == ScanStage.Results }
            ui.runOnIdle {
                assertEquals(2, scan.report.files.size)
                assertTrue(scan.report.files.all { it.format == ScanFormat.EPUB })
                assertTrue(scan.selected.isEmpty())
            }
            ui.onNodeWithText("未下完.epub").assertIsNotEnabled()
            assertTrue(ui.runOnIdle { scan.selected.isEmpty() })
            click("重新扫描")
            assertFalse(ui.runOnIdle { scan.showCovers })
            assertFalse(ui.runOnIdle { scan.hideShelved })
            click("全部可读")
            click("开始扫描")
            waitFor { scan.stage == ScanStage.Results }
            assertEquals(7, ui.runOnIdle { scan.report.files.size })
            assertEquals(0, TreeFixtures.opened.size)
            ui.capture("scan-results")
            click("按来源")
            onList("《山海来信》全本.txt")
            ui.capture("scan-source")
            ui.onNodeWithTag("scanQuery").performTextInput("QQ")
            waitFor { scan.selected.size == 1 }
            onList("山海来信（副本）.txt")
            ui.onNodeWithTag("scanQuery").performTextClearance()
            click("按格式")
            onList("潮声入夜.epub")
            onList("报销发票.pdf")
            assertEquals(4, ui.runOnIdle { scan.selected.size })
            assertTrue(TreeFixtures.opened.isEmpty())
            assertEquals(before, app.database.books().records())
            ui.onNodeWithTag("scanAdd").performClick()
            click("按来源设置新书分类")
            click("确认加入")
            waitFor { scan.stage == ScanStage.Summary }
            ui.capture("scan-summary")
            val result = ui.runOnIdle { scan.batch }
            assertEquals(1, result.failures.size)
            assertEquals(3, result.added + result.duplicates)
            assertTrue(result.duplicates >= 1)
            assertEquals(setOf("first", "copy", "epub", "office"), TreeFixtures.opened.toSet())
            assertEquals(4, TreeFixtures.opened.size)
            val book = app.database.books().records().single { it.id !in before.map { old -> old.id } && it.format == "TXT" }
            assertEquals("微信", book.category)
            assertEquals(0L, book.opened)
            assertNull(ui.runOnIdle { model.active })
            assertEquals(1, ui.runOnIdle { scan.selected.size })
            click("返回书架")
            waitFor { scan.stage == null }
        } finally {
            ui.runOnIdle { scan.enableCovers(oldPreference); scan.enableShelfFilter(oldFilter) }
            IntentStubberRegistry.reset()
            TreeFixtures.entries = emptyList()
            TreeFixtures.opened.clear()
        }
    }

    @Test fun quickPickEmptyResultSourceSelectionRotationAndForgetFolder() {
        val app = ui.activity.application as QuietApplication
        check(app.packageName.endsWith(".qa"))
        val uri = DocumentsContract.buildTreeDocumentUri(app.packageName + ".scanfixtures", "choice")
        TreeFixtures.entries = listOf(
            Entry("choice", "", "样书目录"), Entry("wx", "choice", "WeChat"),
            Entry("qq", "choice", "QQfile_recv"),
            Entry("a", "wx", "《流萤》.txt", "未读甲".toByteArray()),
            Entry("b", "wx", "《小港》.txt", "未读乙".toByteArray()),
            Entry("c", "qq", "《北风》.txt", "未读丙".toByteArray())
        )
        TreeFixtures.opened.clear()
        IntentStubberRegistry.load { request ->
            assertEquals(Intent.ACTION_OPEN_DOCUMENT_TREE, request.action)
            Instrumentation.ActivityResult(Activity.RESULT_OK, Intent().setData(uri))
        }
        val appearance = ui.runOnIdle { model.appearance }
        val oldFilter = ui.runOnIdle { scan.hideShelved }
        try {
            ui.runOnIdle { model.changeStyle(Appearance(Paper.Night)); scan.enableShelfFilter(false) }
            click("扫描找书")
            waitFor { !scan.loading }
            click("PDF")
            click("选择文件夹并扫描")
            waitFor { scan.stage == ScanStage.Results }
            click("调整扫描范围")
            click("全部可读")
            click("开始扫描")
            waitFor { scan.report.files.size == 3 }
            click("按来源")
            click("微信")
            ui.waitUntil(5000) { ui.onAllNodesWithText("全选这组").fetchSemanticsNodes().size == 1 }
            click("全选这组")
            waitFor { scan.selected.size == 2 }
            ui.capture("scan-night")
            click("QQ")
            ui.waitUntil(5000) { ui.onAllNodesWithText("《北风》.txt").fetchSemanticsNodes().isNotEmpty() }
            ui.onNodeWithTag("scanAdd").performClick()
            ui.onNodeWithText("其中 2 个已选文件不在当前筛选结果中。").assertIsDisplayed()
            click("继续挑选")
            click("只看已选")
            ui.waitUntil(5000) { ui.onAllNodesWithText("《流萤》.txt").fetchSemanticsNodes().isNotEmpty() }
            ui.onNodeWithText("《北风》.txt").assertDoesNotExist()
            ui.activityRule.scenario.recreate()
            waitFor { scan.stage == ScanStage.Results && scan.selected.size == 2 }
            click("重新扫描")
            click("继续挑选")
            assertEquals(2, ui.runOnIdle { scan.selected.size })
            click("重新扫描")
            click("放弃选择")
            ui.onNodeWithContentDescription("移除 样书目录").performClick()
            click("移除")
            waitFor { scan.folders.isEmpty() && !scan.loading }
            assertTrue(TreeFixtures.opened.isEmpty())
        } finally {
            ui.runOnIdle { model.changeStyle(appearance); scan.enableShelfFilter(oldFilter) }
            IntentStubberRegistry.reset()
            TreeFixtures.entries = emptyList()
            TreeFixtures.opened.clear()
        }
    }

    @Test fun fullStorageDeclineDoesNotStartScanOrBlockFolderMode() {
        if (Build.VERSION.SDK_INT < 30 || android.os.Environment.isExternalStorageManager()) return
        val calls = AtomicInteger()
        IntentStubberRegistry.load { request ->
            assertTrue(request.action == Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION ||
                request.action == Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION)
            calls.incrementAndGet()
            Instrumentation.ActivityResult(Activity.RESULT_CANCELED, null)
        }
        try {
            click("扫描找书")
            waitFor { !scan.loading }
            click("手机共享存储")
            click("开始扫描")
            assertEquals(0, calls.get())
            click("去系统设置")
            waitFor { calls.get() == 1 && scan.message.isNotEmpty() }
            assertEquals(ScanStage.Setup, ui.runOnIdle { scan.stage })
            click("指定文件夹")
            ui.onNodeWithText("添加文件夹").assertHasClickAction()
        } finally { IntentStubberRegistry.reset() }
    }
}
