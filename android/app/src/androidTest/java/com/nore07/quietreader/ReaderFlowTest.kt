package com.nore07.quietreader

import android.view.ViewGroup
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.click
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeRight
import androidx.core.view.descendants
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ReaderFlowTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()
    private val model get() = ui.activity.model

    private fun waitFor(condition: () -> Boolean) = ui.waitUntil(20_000) { ui.runOnIdle(condition) }
    private fun page() = (ui.activity.window.decorView as ViewGroup).descendants.filterIsInstance<PageText>().firstOrNull()

    @Test fun readTurnChangeTypeRecreateAndResume() {
        ui.runOnIdle {
            check(ui.activity.packageName.endsWith(".qa"))
            model.closeBook()
            model.changeStyle(Appearance())
            model.sample()
        }
        waitFor { !model.working }
        ui.runOnIdle { assertNotNull("试读书载入失败", model.active) }
        waitFor { page() != null }
        ui.runOnIdle { model.jump(Position()) }
        waitFor { page()?.text?.startsWith("第一章") == true }
        ui.capture("reader")
        ui.onNodeWithTag("readerPage").performTouchInput { swipeLeft() }
        waitFor { model.position != Position() }
        val anchor = ui.runOnIdle { model.position }
        ui.onNodeWithTag("readerPage").performTouchInput { swipeRight() }
        waitFor { model.position == Position() }
        ui.onNodeWithTag("readerPage").performTouchInput { click(centerRight.copy(x = width * .85f)) }
        waitFor { model.position == anchor }
        ui.onNodeWithTag("readerPage").performTouchInput { click(center) }
        ui.capture("controls")
        ui.onNodeWithText("排版").performClick()
        waitFor { model.panel == Panel.Typeset }
        ui.waitUntil(5_000) { ui.onAllNodesWithText("增大").fetchSemanticsNodes().isNotEmpty() }
        ui.onNodeWithText("增大").performClick()
        ui.onNodeWithText("夜读").performClick()
        ui.onNodeWithContentDescription("关闭面板").performClick()
        waitFor { model.appearance.paper == Paper.Night && model.appearance.size == 20 && page() != null }
        ui.runOnIdle { assertEquals(anchor, model.position) }
        ui.capture("night")
        ui.onNodeWithText("目录").performClick()
        ui.waitUntil(5_000) { ui.onAllNodesWithText("第三章 回水湾").fetchSemanticsNodes().isNotEmpty() }
        ui.onNodeWithText("第三章 回水湾").performClick()
        waitFor { model.position.chapter == 2 && page()?.text?.contains("回水湾") == true }
        ui.activityRule.scenario.recreate()
        waitFor { model.position.chapter == 2 && page() != null }
        ui.onNodeWithTag("readerPage").performTouchInput { click(center) }
        ui.onNodeWithContentDescription("回到书架").performClick()
        ui.capture("shelf")
        ui.onNodeWithText("继续阅读").assertIsDisplayed().performClick()
        waitFor { model.active != null && !model.working && page() != null }
        ui.runOnIdle {
            assertEquals(2, model.position.chapter)
            assertEquals(Paper.Night, model.appearance.paper)
            assertEquals(20, model.appearance.size)
            model.changeStyle(Appearance())
        }
    }
}
