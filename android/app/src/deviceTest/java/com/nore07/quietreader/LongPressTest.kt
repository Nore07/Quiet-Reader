package com.nore07.quietreader

import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import android.view.ViewConfiguration
import androidx.compose.ui.test.*
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

/** Inject a real timed press inside the QA page. The OS controls native text selection. */
@RunWith(AndroidJUnit4::class)
class LongPressTest : ReaderDriver() {
    @Test fun holdAndSelectDoesNotTurnOrOpenMenu() = checkPress(ReadingMode.Curl)

    @Test fun holdInLongScrollingTextStillSelectsNativeWords() = checkPress(ReadingMode.Scroll)

    private fun checkPress(mode: ReadingMode) {
        val more = if (mode == ReadingMode.Scroll) "一只小船从天边飘来。".repeat(180) else ""
        openFixture("试验.txt", ("第一章 送信\n陆行舟在渡口等信，阿舟收到了。" + more).toByteArray())
        ui.runOnIdle { model.chooseReadingMode(mode) }
        try { verifyPress(mode) }
        finally { ui.runOnIdle { model.chooseReadingMode(ReadingMode.Curl) } }
    }

    private fun verifyPress(mode: ReadingMode) {
        waitFor { page()?.text?.contains("陆行舟") == true }
        val point = wordOffset("陆行舟")
        val origin = ui.runOnIdle {
            val view = page()!!
            check(view.hasWindowFocus() && view.context.packageName.endsWith(".qa"))
            IntArray(2).also { view.getLocationOnScreen(it) }
        }
        val ins = InstrumentationRegistry.getInstrumentation()
        val start = SystemClock.uptimeMillis()
        fun inject(action: Int) {
            val event = MotionEvent.obtain(start, SystemClock.uptimeMillis(), action, origin[0] + point.x, origin[1] + point.y, 0)
            event.source = InputDevice.SOURCE_TOUCHSCREEN
            try { ins.sendPointerSync(event) } finally { event.recycle() }
        }
        inject(MotionEvent.ACTION_DOWN)
        SystemClock.sleep(ViewConfiguration.getLongPressTimeout() + 350L)
        inject(MotionEvent.ACTION_UP)
        waitFor { page()?.hasSelection() == true }
        ui.runOnIdle { assertFalse(model.menu); assertEquals(Position(), model.position) }
        ui.capture(if (mode == ReadingMode.Scroll) "scroll-selection" else "selection")
        ui.onNodeWithTag("selectCreate").performClick()
        waitFor { model.panel == Panel.EditTerm }
        click("取消")
        ui.runOnIdle { assertTrue(model.terms.isEmpty()); assertEquals(Position(), model.position) }
    }
}
