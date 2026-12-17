package com.nore07.quietreader

import android.view.ViewGroup
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.core.view.descendants
import org.junit.Rule

abstract class ReaderDriver {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()
    protected val model get() = ui.activity.model

    protected fun waitFor(condition: () -> Boolean) = ui.waitUntil(15_000) { ui.runOnIdle(condition) }

    protected fun page() = (ui.activity.window.decorView as ViewGroup)
        .descendants.filterIsInstance<PageText>().firstOrNull()

    protected fun openFixture(name: String, bytes: ByteArray) {
        ui.runOnIdle {
            check(ui.activity.packageName.endsWith(".qa"))
            model.closeBook()
            model.changeStyle(Appearance())
            model.importStream(name) { bytes.inputStream() }
        }
        waitFor { !model.working }
        ui.runOnIdle {
            checkNotNull(model.active) { "未能打开验证样书" }
            model.jump(Position())
        }
    }

    protected fun click(label: String) {
        ui.waitUntil(5_000) { ui.onAllNodesWithText(label).fetchSemanticsNodes().isNotEmpty() }
        ui.onNodeWithText(label).performClick()
    }

    protected fun tapPage() = ui.onNodeWithTag("readerPage").performTouchInput { click(center) }

    protected fun wordOffset(word: String): Offset = ui.runOnIdle {
        val view = requireNotNull(page())
        val n = view.text.indexOf(word)
        check(n >= 0)
        val layout = view.layout
        val line = layout.getLineForOffset(n)
        val h = layout.getPrimaryHorizontal(n)
        val y = (layout.getLineBaseline(line) - view.textSize / 3)
        Offset(h + view.textSize * .33f, y)
    }

    protected fun tapWord(word: String) {
        val offset = wordOffset(word)
        ui.onNodeWithTag("readerPage").performTouchInput { click(offset) }
    }
}
