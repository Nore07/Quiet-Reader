package com.nore07.quietreader

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.*
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PdfReadingModeTest : ReaderDriver() {
    @Test fun realFoldScrollingPinchAndReturnToSamePage() {
        openFixture("旅途.pdf", PdfFixture.make())
        ui.waitUntil(10000) { ui.onAllNodesWithTag("pdfRendered").fetchSemanticsNodes().isNotEmpty() }
        val page = ui.onNodeWithTag("pdfPage")
        page.performTouchInput {
            down(Offset(width * .9f, height * .80f))
            moveTo(Offset(width * .51f, height * .72f), 175)
        }
        ui.waitUntil(8000) { ui.onAllNodesWithTag("curlPaper").fetchSemanticsNodes().isNotEmpty() }
        assertEquals("PDF 页码栏应随纸张一起翻动", ui.onRoot().getUnclippedBoundsInRoot(),
            ui.onNodeWithTag("curlPaper").getUnclippedBoundsInRoot())
        ui.capture("curl-pdf")
        page.performTouchInput { up() }
        waitFor { model.position.chapter == 1 }
        page.performTouchInput { click(center) }
        click("上下滚动")
        try {
            ui.onNodeWithTag("verticalPdf").assertIsDisplayed()
            ui.waitUntil(10000) { ui.onAllNodesWithTag("pdf-sheet-1").fetchSemanticsNodes().isNotEmpty() }
            ui.capture("scroll-pdf")
            page.performTouchInput { swipeUp(durationMillis = 490) }
            waitFor { model.position.chapter > 1 }
            ui.waitForIdle()
            val after = ui.runOnIdle { model.position }
            page.performTouchInput {
                down(0, center - Offset(width * .08f, 0f))
                down(1, center + Offset(width * .08f, 0f))
                for (n in 1..10) {
                    val offset = Offset(width * (.08f + n * .016f), 0f)
                    updatePointerTo(0, center - offset)
                    updatePointerTo(1, center + offset)
                    move(24)
                }
                up(1); up(0)
            }
            ui.waitUntil(5000) { ui.onAllNodesWithText("复位", substring = true).fetchSemanticsNodes().isNotEmpty() }
            ui.waitUntil(8000) {
                (after.chapter - 1..after.chapter + 1).any { i ->
                    ui.onAllNodesWithTag("pdf-detail-" + i).fetchSemanticsNodes().isNotEmpty()
                }
            }
            ui.capture("scroll-pdf-zoom")
            ui.onNodeWithText("复位", substring = true).performClick()
            ui.runOnIdle {
                assertEquals(after, model.position)
                model.navigate(Position(11))
            }
            ui.waitUntil(10000) { ui.onAllNodesWithTag("pdf-sheet-11").fetchSemanticsNodes().isNotEmpty() }
            ui.onNodeWithTag("pdf-sheet-11").assertIsDisplayed()
            page.performTouchInput { click(center) }
            click("仿真翻页")
            ui.waitUntil(10000) { ui.onAllNodesWithTag("pdfRendered").fetchSemanticsNodes().isNotEmpty() }
            ui.runOnIdle { assertEquals(Position(11), model.position) }
            page.performTouchInput { swipeRight() }
            waitFor { model.position.chapter == 10 }
        } finally { ui.runOnIdle { model.chooseReadingMode(ReadingMode.Curl) } }
    }
}
