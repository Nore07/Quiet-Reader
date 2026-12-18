package com.nore07.quietreader

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.*
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PageTurnFlowTest : ReaderDriver() {
    private fun start(direction: Int) {
        ui.onNodeWithTag("readerPage").performTouchInput {
            down(Offset(width * (if (direction > 0) .91f else .09f), height * .78f))
            moveTo(Offset(width * (if (direction > 0) .53f else .60f), height * .70f), 190)
        }
        ui.waitUntil(5000) { ui.onAllNodesWithTag("curlPaper").fetchSemanticsNodes().isNotEmpty() }
        val sheet = ui.onNodeWithTag("curlPaper").assertIsDisplayed().getUnclippedBoundsInRoot()
        assertEquals("卷页应覆盖章名栏、正文、进度栏和上下留白", ui.onRoot().getUnclippedBoundsInRoot(), sheet)
    }

    @Test fun heldDragShowsBothPagesAndCanReturnToItsOriginOrCompleteExactlyOnce() {
        openFixture("潮汐.txt", ("第一章 岸边\n" + (1..120).joinToString("\n") { n ->
            "第" + n + "段。潮水退下去，露出一小片白色的沙滩。远处的灯依旧亮着。"
        }).toByteArray())
        waitFor { page()?.text?.contains("第一章") == true }
        start(1)
        ui.capture("curl-forward")
        ui.runOnIdle { assertEquals(Position(), model.position) }
        ui.onNodeWithTag("readerPage").performTouchInput {
            moveTo(Offset(width * .90f, height * .78f), 190)
            up()
        }
        ui.waitForIdle()
        ui.runOnIdle { assertEquals(Position(), model.position); assertFalse(model.menu) }
        ui.onNodeWithTag("curlPaper").assertDoesNotExist()
        ui.onNodeWithTag("readerPage").performTouchInput { click(Offset(width * .8f, height * .5f)) }
        waitFor { model.position.offset > 0 }
        val second = ui.runOnIdle { model.position }
        start(-1)
        ui.capture("curl-backward")
        ui.onNodeWithTag("readerPage").performTouchInput { up() }
        waitFor { model.position == Position() }
        start(1)
        ui.onNodeWithTag("readerPage").performTouchInput { up() }
        waitFor { model.position == second }
        ui.runOnIdle { assertFalse(model.menu) }
    }

    @Test fun crossChapterCancelAndNightModeKeepRealContentAndPosition() {
        openFixture("月下.txt", ("第一章 湖畔\n暮色里，灯亮起来了。\n第二章 回家\n" +
            "窄窄的青石路通向一座白墙小院。\n".repeat(30)).toByteArray())
        ui.runOnIdle { model.changeStyle(Appearance(paper = Paper.Night)) }
        waitFor { page()?.text?.contains("湖畔") == true }
        start(1)
        ui.capture("curl-night")
        ui.onNodeWithTag("readerPage").performTouchInput { cancel() }
        ui.waitUntil(5000) { ui.onAllNodesWithTag("curlPaper").fetchSemanticsNodes().isEmpty() }
        ui.waitForIdle()
        ui.runOnIdle { assertEquals(Position(), model.position) }
        ui.onNodeWithTag("readerPage").performTouchInput { swipeLeft() }
        waitFor { model.position.chapter == 1 && page()?.text?.contains("回家") == true }
        ui.onNodeWithTag("readerPage").performTouchInput { swipeRight() }
        waitFor { model.position.chapter == 0 && page()?.text?.contains("湖畔") == true }
        ui.runOnIdle { assertEquals("回翻到第一章后应定位到真正的页首", Position(), model.position) }
        ui.onNodeWithText("全书 0%").assertIsDisplayed()
        ui.runOnIdle { model.changeStyle(Appearance()) }
    }
}
