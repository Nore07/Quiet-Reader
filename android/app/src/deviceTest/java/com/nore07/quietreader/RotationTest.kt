package com.nore07.quietreader

import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.view.ViewGroup
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.*
import androidx.core.view.descendants
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry
import androidx.test.runner.lifecycle.Stage
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class RotationTest : ReaderDriver() {
    @Test fun originalQuoteVisibleInBothOrientationsWithoutChangingSystemSettings() {
        val prefix = "第一章 河港\n" + "青色的河岸向远处延伸，船还没有靠岸。".repeat(40)
        val text = prefix + "𠮷野。灯塔。" + "浓雾裹住远山。".repeat(300)
        openFixture("旋转.txt", text.toByteArray())
        val p = Position(0, prefix.length)
        ui.runOnIdle { model.jump(p); model.changeStyle(Appearance(Paper.Night, 23)) }
        waitFor { page()?.text?.contains("𠮷") == true }
        try {
            for ((request, expected) in listOf(
                ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE to Configuration.ORIENTATION_LANDSCAPE,
                ActivityInfo.SCREEN_ORIENTATION_PORTRAIT to Configuration.ORIENTATION_PORTRAIT
            )) {
                val previous = ui.runOnIdle { ui.activity }
                val rotating = previous.resources.configuration.orientation != expected
                ui.runOnUiThread { previous.requestedOrientation = request }
                // During recreation a nested Espresso idle wait can block the outer timeout.
                // Read the resumed activity directly until the new layout displays the original quote.
                ui.waitUntil(15_000) {
                    ui.runOnUiThread {
                        val current = ActivityLifecycleMonitorRegistry.getInstance()
                            .getActivitiesInStage(Stage.RESUMED).filterIsInstance<MainActivity>().singleOrNull()
                        current != null && (!rotating || current !== previous) &&
                            current.resources.configuration.orientation == expected &&
                            (current.window.decorView as ViewGroup).descendants.filterIsInstance<PageText>()
                                .any { it.isAttachedToWindow && it.text.contains("𠮷") }
                    }
                }
                ui.runOnIdle {
                    assertEquals(p, model.position)
                    assertEquals(Paper.Night, model.appearance.paper)
                    assertEquals(23, model.appearance.size)
                }
                if (expected == Configuration.ORIENTATION_LANDSCAPE) {
                    val body = ui.onNodeWithTag("readerPage")
                    body.performTouchInput {
                        down(Offset(width * .92f, height * .2f))
                        moveTo(Offset(width * .52f, height * .36f), 180)
                    }
                    ui.waitUntil(5000) { ui.onAllNodesWithTag("curlPaper").fetchSemanticsNodes().isNotEmpty() }
                    assertEquals(ui.onRoot().getUnclippedBoundsInRoot(),
                        ui.onNodeWithTag("curlPaper").getUnclippedBoundsInRoot())
                    ui.capture("curl-landscape")
                    body.performTouchInput { cancel() }
                    ui.waitForIdle()
                    ui.runOnIdle { assertEquals(p, model.position) }
                }
                tapPage()
                ui.onNodeWithText("词条").assertIsDisplayed()
                ui.onNodeWithText("排版").assertIsDisplayed()
                ui.onNodeWithContentDescription("回到书架").assertIsDisplayed()
                val picker = ui.onNodeWithText("上下滚动").assertIsDisplayed().getUnclippedBoundsInRoot()
                val book = ui.onNodeWithContentDescription("回到书架").getUnclippedBoundsInRoot()
                if (expected == Configuration.ORIENTATION_LANDSCAPE &&
                    ui.activity.resources.configuration.screenWidthDp >= 490) {
                    assertTrue("横屏时切换方式应与书名同行", picker.top < book.bottom && picker.bottom > book.top)
                } else assertTrue(picker.top >= book.bottom)
                ui.capture(if (expected == Configuration.ORIENTATION_LANDSCAPE) "landscape" else "portrait")
                ui.runOnIdle { model.menu = false }
            }
        } finally {
            ui.runOnIdle {
                model.changeStyle(Appearance())
                ui.activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
                model.closeBook()
            }
        }
    }
}
