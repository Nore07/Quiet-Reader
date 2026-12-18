package com.nore07.quietreader

import androidx.compose.ui.test.*
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class BookcaseFlowTest : ReaderDriver() {
    @Test fun takeOutAndReturnKeepsTheSelectedShelfAndQuery() {
        openFixture("松林晚照.txt", "第一章 林间\n一束橙色的光穿过松林。".toByteArray())
        val id = ui.runOnIdle {
            val book = model.active!!.book
            model.closeBook()
            model.editBook(book)
            model.updateBook("松林晚照", "山间随笔", false)
            book.id
        }
        waitFor { model.panel == null }
        ui.onNodeWithContentDescription("搜索书架").performClick()
        ui.onNodeWithTag("shelfQuery").performTextReplacement("松林")
        ui.onNodeWithText("山间随笔").performScrollTo().assertIsDisplayed().performClick()
        ui.onNodeWithTag("volume-" + id).assertIsDisplayed().performClick()
        waitFor { model.active?.book?.id == id && page() != null }
        tapPage()
        ui.onNodeWithContentDescription("回到书架").performClick()
        ui.onNodeWithTag("shelfQuery").assertTextContains("松林")
        ui.onNode(hasText("山间随笔") and isSelectable()).assertIsSelected()
        ui.onNodeWithTag("volume-" + id).assertIsDisplayed()
    }
}
