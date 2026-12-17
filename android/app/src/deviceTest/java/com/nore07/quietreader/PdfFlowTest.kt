package com.nore07.quietreader

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.*
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PdfFlowTest : ReaderDriver() {
    private fun rendered() = ui.waitUntil(10_000) {
        ui.onAllNodesWithTag("pdfRendered").fetchSemanticsNodes().isNotEmpty()
    }
    private fun to(number: Int) {
        ui.onNodeWithTag("pdfPage").performTouchInput { click(center) }
        ui.onNodeWithText("排版").assertDoesNotExist()
        ui.onNodeWithText("搜索").assertDoesNotExist()
        ui.onNodeWithText("词条").assertDoesNotExist()
        click("跳页")
        ui.onNodeWithTag("pageNumber").performTextReplacement(number.toString())
        click("前往")
        waitFor { !model.menu && model.position.chapter == number - 1 }
        rendered()
    }

    @Test fun pinchPanMakeNoteResumeAndJump() {
        openFixture("原页.pdf", PdfFixture.make())
        rendered()
        ui.capture("pdf-text")
        to(12)
        ui.capture("pdf-scan")
        ui.onNodeWithTag("pdfPage").performTouchInput {
            down(0, center - Offset(width * .09f, 0f))
            down(1, center + Offset(width * .09f, 0f))
            for (step in 1..10) {
                val separation = Offset(width * (.09f + step * .019f), 0f)
                updatePointerTo(0, center - separation)
                updatePointerTo(1, center + separation)
                move(24)
            }
            up(1)
            up(0)
        }
        ui.waitUntil(5000) { ui.onAllNodesWithText("复位", substring = true).fetchSemanticsNodes().isNotEmpty() }
        ui.onNodeWithTag("pdfPage").performTouchInput { swipeLeft() }
        ui.runOnIdle { assertEquals(11, model.position.chapter) }
        ui.capture("pdf-zoom")
        ui.onNodeWithTag("pdfPage").performTouchInput { click(center) }
        click("书签")
        ui.waitForIdle()
        if (ui.onAllNodesWithText("添加当前位置").fetchSemanticsNodes().isNotEmpty()) click("添加当前位置")
        else click("编辑当前位置的书签")
        ui.onNodeWithTag("bookmarkNote").performTextReplacement("影印页复查")
        click("保存")
        ui.waitUntil(5000) { ui.onAllNodesWithText("影印页复查").fetchSemanticsNodes().isNotEmpty() }
        val id = ui.runOnIdle { model.active!!.book.id.also { model.closeBook() } }
        ui.runOnIdle { model.open(id) }
        waitFor { !model.working && model.position.chapter == 11 }
        rendered()
        to(20)
        ui.onNodeWithTag("pdfPage").performTouchInput { click(center) }
        click("书签")
        click("影印页复查")
        waitFor { model.position.chapter == 11 && !model.menu }
        rendered()
        ui.runOnIdle { model.closeBook() }
    }
}
