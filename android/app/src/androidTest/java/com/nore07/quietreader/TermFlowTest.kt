package com.nore07.quietreader

import android.text.Selection
import android.text.Spannable
import android.text.Spanned
import android.text.style.UnderlineSpan
import androidx.compose.ui.test.*
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class TermFlowTest : ReaderDriver() {
    private fun select(name: String, action: String) {
        ui.runOnIdle {
            val view = requireNotNull(page())
            val start = view.text.indexOf(name)
            check(start >= 0)
            Selection.setSelection(view.text as Spannable, start, start + name.length)
        }
        ui.waitUntil(5000) { ui.onAllNodesWithTag("select$action").fetchSemanticsNodes().isNotEmpty() }
        ui.onNodeWithTag("select$action").performClick()
    }

    @Test fun createUndoAliasEditCardAndSearchFromBothEntryPoints() {
        val body = "第一章 潮声\n陆行舟在家。小舟、阿舟。\n第二章 潮落\n阿舟呼唤小舟。陆行舟应声回头。"
        openFixture("同一人.txt", body.toByteArray())
        waitFor { page()?.text?.contains("陆行舟") == true }
        ui.runOnIdle { model.terms.forEach { model.removeTerm(it) } }
        waitFor { model.terms.isEmpty() }
        ui.runOnIdle { model.dismiss() }
        select("陆行舟", "Create")
        ui.onNodeWithTag("termNote").performTextReplacement("渡船上的人")
        ui.onNodeWithTag("termAliases").performTextReplacement("阿舟")
        click("保存")
        waitFor { model.panel == Panel.TermCard && model.terms.size == 1 }
        ui.onNodeWithContentDescription("关闭面板").performClick()
        select("小舟", "Alias")
        ui.onNodeWithTag("termFilter").performTextReplacement("船上的")
        click("陆行舟")
        waitFor { model.terms.single().aliases.size == 2 }
        click("撤销")
        waitFor { model.terms.single().aliases == listOf("阿舟") }
        ui.runOnIdle {
            assertEquals("渡船上的人", model.terms.single().note)
            assertEquals(Position(), model.position)
        }
        select("小舟", "Alias")
        click("陆行舟")
        waitFor { model.terms.single().aliases.size == 2 && model.panel == null }
        ui.capture("terms")
        tapWord("陆行舟")
        waitFor { model.panel == Panel.TermCard }
        click("查全书")
        waitFor { model.search.results.items.size == 6 }
        ui.onNodeWithText("全书搜索 · 含别名").assertIsDisplayed()
        ui.onNodeWithTag("searchBox").performTextReplacement("小舟")
        waitFor { model.search.results.items.size == 2 && model.search.query.aliases.isEmpty() }
        ui.onNodeWithTag("result1").performClick()
        waitFor { model.position.chapter == 1 && page() != null }
        tapPage()
        ui.onNodeWithContentDescription("跳转后退").performClick()
        waitFor { model.position == Position() && page()?.text?.contains("陆行舟") == true }
        tapPage()
        click("词条")
        ui.onNodeWithContentDescription("查找「陆行舟」").performClick()
        waitFor { model.search.results.items.size == 6 }
        ui.onNodeWithContentDescription("关闭面板").performClick()
        ui.runOnIdle { model.stopSearch(); model.menu = false }
        tapWord("阿舟")
        click("编辑")
        ui.onNodeWithTag("termName").performTextReplacement("陆舟")
        ui.onNodeWithTag("termNote").performTextReplacement("新的说明")
        click("保存")
        waitFor { model.panel == Panel.TermCard }
        ui.onNodeWithContentDescription("关闭面板").performClick()
        val id = ui.runOnIdle { model.active!!.book.id.also { model.closeBook() } }
        ui.runOnIdle { model.open(id) }
        waitFor { !model.working && page()?.text?.contains("陆行舟") == true }
        ui.runOnIdle {
            val term = model.terms.single()
            assertEquals("陆舟", term.name)
            assertEquals("新的说明", term.note)
            assertEquals(listOf("阿舟", "小舟"), term.aliases)
            val text = page()!!.text as Spanned
            val old = text.toString().indexOf("陆行舟")
            assertEquals(0, text.getSpans(old, old + 3, UnderlineSpan::class.java).size)
        }
        tapWord("小舟")
        waitFor { model.panel == Panel.TermCard }
        ui.onNodeWithContentDescription("关闭面板").performClick()
        ui.runOnIdle { assertEquals(Position(), model.position) }
    }

    @Test fun epubSelectionMarksBothOccurrencesWithoutChangingParagraph() {
        openFixture("云层.epub", EpubFixture.create(3, metadata = """<meta name="fixture" content="terms"/>"""))
        waitFor { page()?.text?.contains("归人") == true }
        ui.runOnIdle { model.terms.forEach { model.removeTerm(it) } }
        waitFor { model.terms.isEmpty() }
        ui.runOnIdle { model.dismiss() }
        select("归人", "Create")
        ui.onNodeWithTag("termNote").performTextReplacement("信的收件人")
        click("保存")
        waitFor { model.panel == Panel.TermCard }
        click("查全书")
        waitFor { model.search.results.items.size == 2 }
        ui.runOnIdle { model.showResult(1) }
        waitFor { page()?.text?.contains("归人") == true && model.position.offset > 50 }
        ui.runOnIdle {
            assertEquals(model.active!!.doc.chapters[0].text.lastIndexOf("归人"), model.position.offset)
        }
    }
}
