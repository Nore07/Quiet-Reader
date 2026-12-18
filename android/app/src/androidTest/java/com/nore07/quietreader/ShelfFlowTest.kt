package com.nore07.quietreader

import androidx.compose.ui.test.*
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ShelfFlowTest : ReaderDriver() {
    @Test fun repeatedOpenAndCloseKeepsLastPosition() {
        openFixture("长路.txt", "第一章 去\n灯塔。\n第二章 回\n归程。".toByteArray())
        val id = ui.runOnIdle { model.active!!.book.id }
        repeat(8) { i ->
            val expected = Position(i % 2, 4)
            ui.runOnIdle {
                model.jump(expected)
                model.closeBook()
                model.open(id)
            }
            waitFor { !model.working }
            ui.runOnIdle {
                assertEquals(id, model.active?.book?.id)
                assertEquals(expected, model.position)
            }
        }
        ui.runOnIdle { model.closeBook() }
    }

    @Test fun searchRenameCategorizeAndCancelRemoval() {
        openFixture("雨中的路.txt", "雨中归来的信使。".toByteArray())
        val title = ui.runOnIdle { model.active!!.book.title.also { model.closeBook() } }
        ui.waitUntil(5000) { ui.onAllNodesWithContentDescription("搜索书架").fetchSemanticsNodes().isNotEmpty() }
        ui.onNodeWithContentDescription("搜索书架").performClick()
        ui.onNodeWithTag("shelfQuery").performTextReplacement(title)
        ui.onNodeWithContentDescription("整理《" + title + "》").performScrollTo().assertIsDisplayed().performClick()
        ui.onNodeWithTag("bookTitle").performTextReplacement("信使手记")
        ui.onNodeWithTag("bookCategory").performTextReplacement("游记")
        click("保存")
        waitFor { model.panel == null }
        ui.onNodeWithTag("shelfQuery").performTextReplacement("信使手记")
        ui.onNodeWithText("游记").performScrollTo().assertIsDisplayed().performClick()
        ui.onNode(hasText("游记") and isSelectable()).assertIsSelected()
        ui.onNodeWithContentDescription("整理《信使手记》").performScrollTo().assertIsDisplayed().performClick()
        click("移出书架")
        click("取消")
        ui.onNodeWithContentDescription("关闭面板").performClick()
        ui.onNode(hasText("信使手记") and hasClickAction() and !hasSetTextAction()).performClick()
        waitFor { !model.working && model.active?.book?.title == "信使手记" }
        ui.runOnIdle { assertEquals("游记", model.active!!.book.category) }
    }
}
