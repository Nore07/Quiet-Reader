package com.nore07.quietreader

import android.text.Spanned
import android.text.style.BackgroundColorSpan
import androidx.compose.ui.test.*
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ToolsFlowTest : ReaderDriver() {
    private fun closeSheet() = ui.onNodeWithContentDescription("关闭面板").performClick()

    @Test fun searchLatestOnlyHighlightStepAndReturnToOrigin() {
        val data = "第一章 试航\n出发。灯塔。\n" + "反复出现的远山，潮水依旧。\n".repeat(1200) +
            "第二章 雨后\n灯塔以北，是回家的路。\n"
        openFixture("远山.txt", data.toByteArray())
        waitFor { page()?.text?.contains("试航") == true }
        tapPage()
        ui.capture("tools")
        click("搜索")
        val field = ui.onNodeWithTag("searchBox")
        field.performTextReplacement("远山")
        field.performTextReplacement("灯塔")
        waitFor { model.search.results.items.size == 2 && !model.search.running }
        ui.onNodeWithTag("result0").performClick()
        waitFor { model.search.selected == 0 && page()?.text?.contains("灯塔") == true }
        ui.runOnIdle {
            val text = page()!!.text as Spanned
            assertTrue(text.getSpans(0, text.length, BackgroundColorSpan::class.java).isNotEmpty())
        }
        ui.onNodeWithContentDescription("下一个结果").performClick()
        waitFor { model.position.chapter == 1 && page()?.text?.contains("灯塔") == true }
        val target = ui.runOnIdle { model.position }
        ui.capture("search-hit")
        ui.onNodeWithContentDescription("上一个结果").performClick()
        waitFor { model.position.chapter == 0 && page() != null }
        ui.onNodeWithContentDescription("下一个结果").performClick()
        waitFor { model.position == target && page() != null }
        tapPage()
        ui.onNodeWithContentDescription("跳转后退").performClick()
        waitFor { model.position == Position() && page() != null }
        tapPage()
        ui.onNodeWithContentDescription("跳转前进").performClick()
        waitFor { model.position == target }
        ui.runOnIdle {
            model.find(SearchQuery("远山"))
            model.closeBook()
            model.sample()
        }
        waitFor { !model.working && model.active?.book?.title == "渡口来信" }
        ui.runOnIdle { assertTrue(model.search.results.items.isEmpty()) }
    }

    @Test fun chapterSeekAndBookmarkSurviveChanges() {
        val data = "第一章 海风\n" + "星光落在海里，谁在等候。\n".repeat(1300) + "第二章 归还\n走到这里。"
        openFixture("海风.txt", data.toByteArray())
        waitFor { page() != null }
        tapPage()
        ui.onNodeWithContentDescription("本章进度").performTouchInput { click(center) }
        waitFor { model.position.offset > 5000 && page() != null }
        val p = ui.runOnIdle { model.position }
        assertEquals(0, p.chapter)
        click("书签")
        waitFor { model.panel == Panel.Bookmarks }
        ui.waitUntil(5000) {
            ui.onAllNodesWithText("添加当前位置").fetchSemanticsNodes().isNotEmpty() ||
                ui.onAllNodesWithText("编辑当前位置的书签").fetchSemanticsNodes().isNotEmpty()
        }
        if (ui.onAllNodesWithText("添加当前位置").fetchSemanticsNodes().isNotEmpty()) click("添加当前位置")
        else click("编辑当前位置的书签")
        ui.onNodeWithTag("bookmarkNote").performTextReplacement("风与星光")
        click("保存")
        ui.waitUntil(5000) { ui.onAllNodesWithText("风与星光").fetchSemanticsNodes().isNotEmpty() }
        closeSheet()
        ui.runOnIdle {
            model.changeStyle(Appearance(margin = 28, paragraph = 10, leading = 155, spacing = 6, size = 21,
                font = BookFont.Serif, paper = Paper.Warm))
            model.jump(Position(1, 0))
        }
        waitFor { page()?.text?.contains("归还") == true }
        click("书签")
        click("风与星光")
        waitFor { model.position == p && page() != null }
        tapPage()
        click("书签")
        ui.waitUntil(5000) { ui.onAllNodesWithContentDescription("编辑书签").fetchSemanticsNodes().isNotEmpty() }
        ui.onAllNodesWithContentDescription("编辑书签")[0].performClick()
        click("删除书签")
        click("删除")
        waitFor { model.panel == Panel.Bookmarks }
        closeSheet()
        ui.runOnIdle { model.changeStyle(Appearance()); model.closeBook() }
    }
}
