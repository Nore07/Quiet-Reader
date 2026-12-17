package com.nore07.quietreader

import android.content.pm.ActivityInfo
import android.content.res.Configuration
import androidx.compose.ui.test.*
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class RotationTest : ReaderDriver() {
    @Test fun originalQuoteVisibleInBothOrientationsWithoutChangingSystemSettings() {
        val prefix = "第一章 河港\n" + "青色的河岸向远处延伸，船还没有靠岸。".repeat(40)
        val text = prefix + "𠮷野。灯塔。" + "浓雾裹住远山。".repeat(50)
        openFixture("旋转.txt", text.toByteArray())
        val p = Position(0, prefix.length)
        ui.runOnIdle { model.jump(p); model.changeStyle(Appearance(Paper.Night, 23)) }
        waitFor { page()?.text?.contains("𠮷") == true }
        try {
            for ((request, expected) in listOf(
                ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE to Configuration.ORIENTATION_LANDSCAPE,
                ActivityInfo.SCREEN_ORIENTATION_PORTRAIT to Configuration.ORIENTATION_PORTRAIT
            )) {
                ui.runOnIdle { ui.activity.requestedOrientation = request }
                waitFor { ui.activity.resources.configuration.orientation == expected && page()?.text?.contains("𠮷") == true }
                ui.runOnIdle {
                    assertEquals(p, model.position)
                    assertEquals(Paper.Night, model.appearance.paper)
                    assertEquals(23, model.appearance.size)
                }
                tapPage()
                ui.onNodeWithText("词条").assertIsDisplayed()
                ui.onNodeWithText("排版").assertIsDisplayed()
                ui.onNodeWithContentDescription("回到书架").assertIsDisplayed()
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
