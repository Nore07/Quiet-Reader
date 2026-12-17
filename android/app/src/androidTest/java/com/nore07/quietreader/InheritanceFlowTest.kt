package com.nore07.quietreader

import androidx.compose.ui.test.*
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class InheritanceFlowTest : ReaderDriver() {
    private fun replace(name: String, alias: String = "") {
        val value = ui.runOnIdle {
            val next = Term(model.active!!.book.id, name, "说明", if (alias.isEmpty()) emptyList() else listOf(alias))
            model.replaceTerm(next, null)
            next
        }
        waitFor { model.terms.any { it.id == value.id } }
        ui.runOnIdle { model.dismiss() }
    }

    private fun clearFixture() {
        while (ui.runOnIdle { model.terms.isNotEmpty() }) {
            val old = ui.runOnIdle { model.terms.first().also { model.removeTerm(it) } }
            waitFor { old !in model.terms }
        }
        ui.runOnIdle { model.dismiss() }
    }

    @Test fun existingAliasConflictSkipsOnlyThatTerm() {
        openFixture("潮水上卷.txt", "潮水上卷，陆行舟与阿舟。".toByteArray())
        clearFixture()
        replace("陆行舟", "阿舟")
        replace("商人", "Luke")
        replace("渡口")
        val original = ui.runOnIdle { model.active!!.book.id }
        openFixture("潮水下卷.txt", "潮水下卷，重逢。".toByteArray())
        clearFixture()
        replace("行商", "luke")
        waitFor { page() != null }
        tapPage()
        click("词条")
        click("跨书继承")
        click("潮水上卷   ·   TXT")
        waitFor { model.sourceTerms.size == 3 }
        click("全选")
        ui.onNodeWithText("将新增 2 条，跳过 1 条", substring = true).assertExists()
        click("确认继承")
        waitFor { model.terms.size == 3 && model.panel == Panel.Terms }
        val copy = ui.runOnIdle { model.terms.single { it.name == "陆行舟" } }
        assertEquals(listOf("阿舟"), copy.aliases)
        ui.runOnIdle { model.replaceTerm(copy.copy(note = "续集说明"), copy) }
        waitFor { model.selectedTerm?.note == "续集说明" }
        ui.runOnIdle { model.closeBook(); model.open(original) }
        waitFor { !model.working && model.active?.book?.id == original }
        ui.runOnIdle {
            assertEquals(3, model.terms.size)
            assertEquals("说明", model.terms.single { it.name == "陆行舟" }.note)
        }
    }
}
