package com.nore07.quietreader

import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.*
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class FullSheetTest : ReaderDriver() {
    private data class Bars(val header: Int, val footer: Int)

    // Hash only the app's page decorations, excluding everything in the text viewport.
    private fun bars() = ui.runOnIdle {
        check(ui.activity.packageName.endsWith(".qa"))
        val root = ui.activity.window.decorView
        val body = requireNotNull(page())
        val origin = IntArray(2).also(body::getLocationInWindow)
        fun band(top: Int, bottom: Int): Int {
            val h = bottom - top
            val bitmap = Bitmap.createBitmap(root.width, h, Bitmap.Config.ARGB_8888)
            try {
                val canvas = Canvas(bitmap)
                canvas.translate(0f, -top.toFloat())
                root.draw(canvas)
                val pixels = IntArray(root.width * h)
                bitmap.getPixels(pixels, 0, root.width, 0, 0, root.width, h)
                return pixels.contentHashCode()
            } finally { bitmap.recycle() }
        }
        Bars(band(0, origin[1]), band(origin[1] + body.height, root.height))
    }

    @Test fun bothBandsBendThenRevealTheActualNextChapterBeforeRelease() {
        val html = "<h1>第一章 夜航</h1><p>夜里，最后一班渡船驶向对岸。</p>"
        openFixture("星河.epub", EpubFixture.create(3, body = html))
        waitFor { page()?.text?.contains("最后一班") == true }
        val original = bars()
        val body = ui.onNodeWithTag("readerPage")
        body.performTouchInput {
            down(Offset(width * .92f, center.y))
            moveTo(Offset(width * .53f, center.y), 170)
        }
        ui.waitUntil(5000) { ui.onAllNodesWithTag("curlPaper").fetchSemanticsNodes().isNotEmpty() }
        ui.capture("curl-epub")
        val bent = bars()
        assertNotEquals("页眉仍然静止", original.header, bent.header)
        assertNotEquals("页脚仍然静止", original.footer, bent.footer)
        body.performTouchInput { moveTo(Offset(-width * .12f, center.y), 180) }
        val revealed = bars()
        assertNotEquals("下一章应使用自己的章名", original.header, revealed.header)
        assertNotEquals("下一页应使用自己的进度", original.footer, revealed.footer)
        ui.runOnIdle { assertEquals(Position(), model.position) }
        ui.capture("curl-revealed")
        body.performTouchInput { up() }
        waitFor { model.position.chapter == 1 && page()?.text?.contains("尾注") == true }
        assertEquals("落页时章名和进度不应闪回或跳动", revealed, bars())
        ui.onNodeWithText("全书 100%").assertIsDisplayed()
        body.performTouchInput {
            down(Offset(width * .08f, center.y))
            moveTo(Offset(width * .52f, center.y), 180)
        }
        ui.waitUntil(5000) { ui.onAllNodesWithTag("curlPaper").fetchSemanticsNodes().isNotEmpty() }
        val previous = bars()
        assertNotEquals(revealed.header, previous.header)
        assertNotEquals(revealed.footer, previous.footer)
        body.performTouchInput { cancel() }
        ui.waitUntil(5000) { ui.onAllNodesWithTag("curlPaper").fetchSemanticsNodes().isEmpty() }
        ui.waitForIdle()
        assertEquals("回翻取消后两栏都应复原", revealed, bars())
        ui.runOnIdle { assertEquals(Position(1), model.position) }
        body.performTouchInput { swipeRight() }
        waitFor { model.position.chapter == 0 && page()?.text?.contains("最后一班") == true }
        assertEquals("跨章回翻后应恢复原页的两栏", original, bars())
        ui.runOnIdle { assertEquals(Position(), model.position) }
    }
}
