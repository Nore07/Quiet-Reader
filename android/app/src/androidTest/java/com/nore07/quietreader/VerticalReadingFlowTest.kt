package com.nore07.quietreader

import androidx.compose.ui.test.*
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class VerticalReadingFlowTest : ReaderDriver() {
    private fun text() = buildString {
        append("第一章 码头\n启航的时候，渡口还没有人。\n")
        append("第二章 远山\n")
        repeat(220) { append("第" + (it + 1) + "日，松林尽头有人等船，身旁的河水静静流过。\n") }
        append("第三章 灯塔\n灯塔在山那边。")
    }.toByteArray()

    @Test fun canStillOpenTheMenuInTheBlankSpaceAtTheEndOfAShortBook() {
        openFixture("小诗.txt", "一水映青山。".toByteArray())
        ui.runOnIdle { model.chooseReadingMode(ReadingMode.Scroll) }
        try {
            waitFor { page() != null }
            tapPage()
            ui.runOnIdle { assertTrue(model.menu) }
            click("仿真翻页")
            ui.runOnIdle { assertEquals(ReadingMode.Curl, model.readingMode) }
        } finally { ui.runOnIdle { model.chooseReadingMode(ReadingMode.Curl) } }
    }

    @Test fun swipingAcrossChaptersPreservesTheAnchorThroughTapModeChangeAndRecreation() {
        openFixture("河边日记.txt", text())
        waitFor { page() != null }
        tapPage()
        click("上下滚动")
        try {
            ui.onNodeWithTag("verticalText").assertIsDisplayed()
            ui.runOnIdle {
                assertEquals("Scroll", ui.activity.getSharedPreferences("appearance", 0).getString("readingMode", null))
            }
            ui.capture("scroll-start")
            ui.onNodeWithTag("readerPage").performTouchInput { swipeUp(durationMillis = 550) }
            waitFor { model.position.chapter == 1 && model.position.offset > 0 }
            ui.waitForIdle()
            val first = ui.runOnIdle { model.position }
            ui.onNodeWithTag("readerPage").performTouchInput { click(centerRight.copy(x = width * .83f)) }
            waitFor { model.position.offset > first.offset }
            ui.waitForIdle()
            val second = ui.runOnIdle { model.position }
            ui.activityRule.scenario.recreate()
            waitFor { page() != null }
            ui.onNodeWithTag("verticalText").assertIsDisplayed()
            ui.runOnIdle { assertEquals(second, model.position) }
            ui.capture("scroll-middle")
            val id = ui.runOnIdle { model.active!!.book.id.also { model.closeBook() } }
            ui.runOnIdle { model.open(id) }
            waitFor { model.active != null && page() != null }
            ui.runOnIdle {
                assertEquals(second, model.position)
                assertEquals(ReadingMode.Scroll, model.readingMode)
            }
            tapPage()
            click("仿真翻页")
            waitFor { page()?.text?.contains("松林尽头") == true }
            ui.onNodeWithTag("verticalText").assertDoesNotExist()
            ui.runOnIdle { assertEquals(second, model.position) }
        } finally { ui.runOnIdle { model.chooseReadingMode(ReadingMode.Curl) } }
    }

    @Test fun explicitJumpToLateChapterAndBackKeepsTheRequestedSentence() {
        openFixture("流式阅读.txt", text())
        val anchor = Position(1, 3232)
        ui.runOnIdle {
            model.chooseReadingMode(ReadingMode.Scroll)
            model.navigate(anchor)
        }
        try {
            waitFor { page() != null }
            ui.runOnIdle {
                assertEquals(anchor, model.position)
                model.navigate(Position(2))
            }
            waitFor { model.position.chapter == 2 }
            ui.onNodeWithTag("scroll-block-2-0").assertIsDisplayed()
            ui.runOnIdle { model.stepHistory(false) }
            waitFor { model.position == anchor }
            ui.onNodeWithTag("scroll-block-2-0").assertDoesNotExist()
            ui.onNodeWithTag("readerPage").performTouchInput { swipeDown(durationMillis = 560) }
            waitFor { model.position.chapter == 1 && model.position.offset < anchor.offset }
        } finally { ui.runOnIdle { model.chooseReadingMode(ReadingMode.Curl) } }
    }
}
