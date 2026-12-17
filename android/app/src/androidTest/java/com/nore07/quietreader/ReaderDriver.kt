package com.nore07.quietreader

import android.view.ViewGroup
import android.view.WindowManager
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.core.view.descendants
import org.junit.Rule
import org.junit.Before

abstract class ReaderDriver {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()
    protected val model get() = ui.activity.model

    @Before fun keepTestWindowVisible() {
        ui.runOnUiThread {
            check(ui.activity.packageName.endsWith(".qa"))
            ui.activity.window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }

    protected fun waitFor(condition: () -> Boolean) = ui.waitUntil(15_000) { ui.runOnIdle(condition) }

    protected fun page() = (ui.activity.window.decorView as ViewGroup)
        .descendants.filterIsInstance<PageText>().firstOrNull()

    protected fun openFixture(name: String, bytes: ByteArray) {
        waitFor { !model.working }
        ui.runOnIdle {
            check(ui.activity.packageName.endsWith(".qa"))
            model.closeBook()
            model.changeStyle(Appearance())
            model.importStream(name) { bytes.inputStream() }
        }
        waitFor { !model.working }
        ui.runOnIdle {
            checkNotNull(model.active) { "未能打开验证样书 " + model.failureKind }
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
        val left = layout.getPrimaryHorizontal(n)
        val right = if (n + 1 < layout.getLineEnd(line)) layout.getPrimaryHorizontal(n + 1) else layout.getLineRight(line)
        val x = (left + right) / 2f
        val y = (layout.getLineTop(line) + layout.getLineBaseline(line)) / 2f
        check(x in 0f..view.width.toFloat() && y in 0f..view.height.toFloat()) {
            "测量字形超出显示区 $x $y, " + view.width + " × " + view.height
        }
        check(view.hitOffset(x, y) in n until n + word.length) { "触点与字形索引不一致" }
        Offset(x, y)
    }

    protected fun tapWord(word: String) {
        val offset = wordOffset(word)
        ui.onNodeWithTag("readerPage").performTouchInput { click(offset) }
    }
}
