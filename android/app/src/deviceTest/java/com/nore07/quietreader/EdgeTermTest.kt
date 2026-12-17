package com.nore07.quietreader

import android.text.Spanned
import android.text.style.UnderlineSpan
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.*
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class EdgeTermTest : ReaderDriver() {
    @Test fun bothEdgesOpenCardsAndChangingBooksCancelsPendingAlias() {
        openFixture("石桥.txt", ("第一章 春光\n" + "桥".repeat(320) + "石桥，小桥。").toByteArray())
        waitFor { page()?.text?.contains("桥") == true }
        val id = ui.runOnIdle { model.active!!.book.id }
        val db = (ui.activity.application as QuietApplication).database
        ui.runOnIdle { model.terms.forEach { model.removeTerm(it) } }
        waitFor { model.terms.isEmpty() }
        ui.runOnIdle {
            model.dismiss()
            model.replaceTerm(Term(id, "桥", "江心的桥"), null)
        }
        waitFor { model.terms.size == 1 && model.panel == Panel.TermCard }
        ui.onNodeWithContentDescription("关闭面板").performClick()
        waitFor {
            val text = page()?.text as? Spanned
            text != null && text.getSpans(0, text.length, UnderlineSpan::class.java).isNotEmpty()
        }
        for (fraction in listOf(.15f, .83f)) {
            val target = ui.runOnIdle {
                val view = page()!!
                val layout = view.layout
                val line = layout.getLineForOffset(view.text.indexOf("桥"))
                val x = view.width * fraction
                val y = (layout.getLineTop(line) + layout.getLineBaseline(line)) / 2f
                assertEquals('桥', view.text[view.hitOffset(x, y)!!])
                Offset(x, y)
            }
            ui.onNodeWithTag("readerPage").performTouchInput { click(target) }
            waitFor { model.panel == Panel.TermCard }
            ui.onNodeWithText("江心的桥").assertIsDisplayed()
            ui.onNodeWithContentDescription("关闭面板").performClick()
            ui.runOnIdle { assertEquals(Position(), model.position) }
        }
        ui.runOnIdle {
            model.selection("小桥", Position(), TextAction.Alias)
            model.addAlias(model.terms.single())
        }
        waitFor { model.canUndoAlias && model.panel == null }
        ui.runOnIdle {
            val term = model.terms.single()
            model.replaceTerm(term.copy(note = "改过的说明"), term)
        }
        waitFor { !model.canUndoAlias && model.panel == Panel.TermCard }
        ui.runOnIdle {
            model.dismiss()
            model.selection("石桥", Position(), TextAction.Alias)
            assertEquals(Panel.PickAlias, model.panel)
            model.closeBook()
            model.sample()
        }
        waitFor { !model.working && model.active?.book?.id != id && page() != null }
        ui.runOnIdle {
            assertNull(model.panel)
            assertEquals("", model.selectedText)
            assertFalse(model.canUndoAlias)
            model.closeBook()
            model.open(id)
        }
        waitFor { !model.working && model.active?.book?.id == id }
        assertEquals(listOf("小桥"), db.terms().list(id).single().aliases)
        ui.runOnIdle {
            assertFalse(model.canUndoAlias)
            assertEquals("改过的说明", model.terms.single().note)
        }
    }
}
