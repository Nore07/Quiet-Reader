package com.nore07.quietreader

import android.text.Spanned
import android.text.style.BackgroundColorSpan
import androidx.compose.ui.test.*
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ReturnFlowTest : ReaderDriver() {
    private fun closeSheet() = ui.onNodeWithContentDescription("关闭面板").performClick()

    @Test fun excerptEditDeleteAndSecondMatchInBothFormats() {
        val txt = "第一章 渡口\n等一个归人。\n" + "海风吹到岸边。\n".repeat(90) + "第二章 灯火\n再等一个归人。"
        val epub = EpubFixture.create(3, metadata = """<meta name="fixture" content="return"/>""")
        val db = (ui.activity.application as QuietApplication).database
        for ((label, data) in listOf("回到灯火.txt" to txt.toByteArray(), "码头.epub" to epub)) {
            openFixture(label, data)
            waitFor { page()?.text?.contains("归人") == true }
            val book = ui.runOnIdle { model.active!! }
            val id = book.book.id
            db.notes().clear(id)
            tapPage()
            click("搜索")
            val query = ui.onNodeWithTag("searchBox")
            query.performTextReplacement("海风")
            query.performTextReplacement("归人")
            waitFor { model.search.results.items.size == 2 && !model.search.running }
            val second = ui.runOnIdle { model.search.results.items.last().position }
            ui.onNodeWithTag("result0").performClick()
            waitFor { model.search.selected == 0 && page() != null }
            ui.onNodeWithContentDescription("下一个结果").performClick()
            waitFor { model.position == second && page()?.text?.contains("归人") == true }
            ui.runOnIdle {
                val displayed = page()!!.text as Spanned
                val spans = displayed.getSpans(0, displayed.length, BackgroundColorSpan::class.java)
                assertEquals(1, spans.size)
                assertEquals("归人", displayed.subSequence(displayed.getSpanStart(spans[0]), displayed.getSpanEnd(spans[0])).toString())
            }
            ui.onNodeWithContentDescription("上一个结果").performClick()
            waitFor { model.search.selected == 0 && page() != null }
            ui.onNodeWithContentDescription("下一个结果").performClick()
            waitFor { model.position == second && page() != null }
            tapPage()
            ui.onNodeWithContentDescription("跳转后退").performClick()
            waitFor { model.position == Position() && page() != null }
            tapPage()
            ui.onNodeWithContentDescription("跳转前进").performClick()
            waitFor { model.position == second && page() != null }
            val empty = Bookmark.at(book, Position())
            val saved = Bookmark.at(book, second).copy(note = "第二处的归人")
            ui.runOnIdle { model.putMark(empty) }
            waitFor { model.panel == Panel.Bookmarks }
            ui.waitUntil(5_000) { ui.onAllNodesWithText(empty.excerpt.trim()).fetchSemanticsNodes().isNotEmpty() }
            ui.onNodeWithText(empty.excerpt.trim()).assertIsDisplayed()
            closeSheet()
            ui.runOnIdle { model.putMark(saved) }
            waitFor { model.panel == Panel.Bookmarks }
            ui.waitUntil(5_000) { ui.onAllNodesWithContentDescription("编辑书签").fetchSemanticsNodes().size == 2 }
            ui.onAllNodesWithContentDescription("编辑书签")[0].performClick()
            click("删除书签")
            click("删除")
            waitFor { model.panel == Panel.Bookmarks }
            closeSheet()
            assertEquals(listOf(saved), db.notes().list(id))
            ui.runOnIdle {
                model.changeStyle(Appearance(Paper.Warm, 23, BookFont.Serif, 160, 6, 9, 18))
                model.jump(Position())
                model.closeBook()
                model.open(id)
            }
            waitFor { !model.working && model.position == Position() && page() != null }
            tapPage()
            click("书签")
            click(saved.note)
            waitFor { model.position == second && page()?.text?.contains("归人") == true }
            ui.runOnIdle { model.closeBook() }
        }
    }
}
