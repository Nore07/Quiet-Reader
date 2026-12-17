package com.nore07.quietreader

import androidx.compose.ui.test.*
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class NoticesTest : ReaderDriver() {
    @Test fun offlineNoticesAreReachableFromSettings() {
        ui.onNodeWithContentDescription("设置").performClick()
        val link = ui.onNodeWithText("开源许可")
        link.performScrollTo().performClick()
        waitFor { model.panel == Panel.Licenses }
        ui.onNodeWithText("静读 Android", substring = true).assertIsDisplayed()
        val text = ui.activity.resources.openRawResource(R.raw.third_party_notices)
            .bufferedReader().use { it.readText() }
        assertTrue(text.contains("org.jsoup:jsoup:") && text.contains("Jonathan Hedley"))
        assertTrue(text.contains("Apache License") && text.contains("END OF TERMS AND CONDITIONS"))
        assertFalse(text.contains("org.readium"))
        ui.onNodeWithContentDescription("关闭面板").performClick()
        waitFor { model.panel == null }
    }
}
