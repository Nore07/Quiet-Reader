package com.nore07.quietreader

import android.view.KeyEvent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.*
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ImmersionFlowTest : ReaderDriver() {
    private fun openText(tag: String = "") {
        openFixture("远帆.txt", ("第一章 风起\n" + "潮水涌向沙岸，海上升起一轮明月。\n".repeat(120) + tag).toByteArray())
        waitFor { page() != null }
    }

    @Test fun settingsStayWithOneBookAndBrightnessReturnsToSystemOnShelf() {
        openText("单本设置" + System.nanoTime())
        val original = ui.runOnIdle { requireNotNull(page()) }
        val id = ui.runOnIdle {
            model.changeStyle(Appearance(Paper.White))
            model.active!!.book.id
        }
        ui.runOnIdle { assertSame("仅换纸色时保留正文", original, page()) }
        tapPage()
        click("沉浸")
        click("这本书单独设置")
        click("跟随系统亮度")
        ui.onNodeWithContentDescription("阅读亮度").performSemanticsAction(
            androidx.compose.ui.semantics.SemanticsActions.SetProgress
        ) { it(32f) }
        ui.runOnIdle { assertEquals(.32f, ui.activity.window.attributes.screenBrightness, .001f) }
        ui.onNodeWithContentDescription("关闭面板").performClick()
        click("上下滚动")
        ui.runOnIdle {
            model.changeStyle(model.appearance.copy(size = 26))
            model.closeBook()
        }
        ui.runOnIdle {
            assertEquals(-1f, ui.activity.window.attributes.screenBrightness)
            model.open(id)
        }
        waitFor { model.active != null && page() != null }
        ui.runOnIdle {
            assertTrue(ui.activity.window.attributes.screenBrightness > 0f)
            model.changeStyle(model.appearance.copy(paper = Paper.Night))
        }
        ui.runOnIdle {
            assertEquals(-1f, ui.activity.window.attributes.screenBrightness)
            model.closeBook()
            assertEquals(19, model.appearance.size)
            assertEquals(Paper.Night, model.appearance.paper)
            assertEquals(ReadingMode.Curl, model.readingMode)
            model.open(id)
        }
        waitFor { model.active != null && page() != null }
        ui.runOnIdle {
            assertEquals(26, model.appearance.size)
            assertEquals(ReadingMode.Scroll, model.readingMode)
        }
        tapPage()
        click("沉浸")
        click("这本书单独设置")
        ui.runOnIdle {
            assertEquals(19, model.appearance.size)
            assertEquals(ReadingMode.Curl, model.readingMode)
            model.configure(Immersion())
            model.closeBook()
        }
        ui.runOnIdle { assertEquals(-1f, ui.activity.window.attributes.screenBrightness) }
    }

    @Test fun thumbZonesAndVolumeKeysRespectReadingState() {
        openText("拇指验证")
        try {
            tapPage()
            click("沉浸")
            click("左手")
            click("音量键翻页")
            click("翻页触感")
            ui.onNodeWithContentDescription("关闭面板").performClick()
            click("收起")
            val body = ui.onNodeWithTag("readerPage")
            body.performTouchInput { click(Offset(width * .2f, height * .75f)) }
            waitFor { model.position.offset > 0 }
            body.performTouchInput { click(Offset(width * .2f, height * .22f)) }
            waitFor { model.position == Position() }
            ui.runOnIdle {
                assertTrue(model.immersion.feedback)
                assertTrue(model.immersion.volume)
                val key = KeyEvent.KEYCODE_VOLUME_DOWN
                assertTrue((ui.activity as android.app.Activity).dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, key)))
                assertTrue((ui.activity as android.app.Activity).dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, key)))
            }
            waitFor { model.position.offset > 0 }
            tapPage()
            ui.runOnIdle { assertTrue(model.menu) }
        } finally { ui.runOnIdle { model.configure(Immersion()) } }
    }

    @Test fun foldedCornerFollowsTheSheetAndReopensExistingMark() {
        openText("折角验证" + System.nanoTime())
        val corner = ui.onNodeWithContentDescription("折角书签")
        corner.performTouchInput { swipe(center, center.copy(y = height * 2f), 320) }
        val folded = ui.onNodeWithContentDescription("编辑折角书签")
        ui.waitUntil(5000) { ui.onAllNodesWithContentDescription("编辑折角书签").fetchSemanticsNodes().isNotEmpty() }
        folded.assertIsDisplayed()
        ui.capture("folded-page")
        ui.onNodeWithTag("readerPage").performTouchInput {
            down(Offset(width * .9f, center.y))
            moveTo(Offset(width * .52f, center.y), 200)
            cancel()
        }
        ui.waitForIdle()
        folded.assertIsDisplayed()
        ui.runOnIdle { assertEquals(Position(), model.position) }
        ui.onNodeWithTag("readerPage").performTouchInput { swipeLeft() }
        waitFor { model.position.offset > 0 }
        corner.assertIsDisplayed()
        ui.onNodeWithTag("readerPage").performTouchInput { swipeRight() }
        waitFor { model.position == Position() }
        folded.performClick()
        ui.onNodeWithText("编辑书签").assertIsDisplayed()
    }
}
