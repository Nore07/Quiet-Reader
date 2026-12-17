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
    @Test fun holdAndSelectDoesNotTurnOrOpenMenu() {
        openFixture("试验.txt", "第一章 送信\n陆行舟在渡口等信，阿舟收到了。".toByteArray())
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
        ui.capture("selection")
        ui.onNodeWithTag("selectCreate").performClick()
        waitFor { model.panel == Panel.EditTerm }
        click("取消")
        ui.runOnIdle { assertTrue(model.terms.isEmpty()); assertEquals(Position(), model.position) }
    }
}
