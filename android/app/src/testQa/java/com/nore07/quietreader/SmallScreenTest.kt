package com.nore07.quietreader

import androidx.compose.ui.test.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [31], qualifiers = "zh-rCN-w320dp-h568dp-port-xhdpi")
class SmallScreenTest : ReaderDriver() {
    @Test fun scanSetupAndFiltersStayReachableWithLargeText() {
        RuntimeEnvironment.setFontScale(1.55f)
        try {
            ui.activityRule.scenario.recreate()
            val enter = ui.onNode(hasText("扫描找书") or hasContentDescription("扫描找书"))
            if (!enter.isDisplayed()) enter.performScrollTo()
            enter.assertIsDisplayed().performClick()
            waitFor { !ui.activity.scan.loading }
            ui.onNodeWithText("EPUB").performScrollTo().assertIsDisplayed().performClick()
            ui.onNodeWithText("TXT").performScrollTo().assertIsDisplayed().performClick()
            assertEquals(setOf(ScanFormat.EPUB, ScanFormat.TXT), ui.runOnIdle { ui.activity.scan.formats })
            ui.onNodeWithText("添加文件夹").performScrollTo().assertIsDisplayed().assertHasClickAction()
            ui.onNodeWithText("选择文件夹并扫描").assertIsDisplayed().assertHasClickAction()
            ui.onNodeWithContentDescription("返回书架").performClick()
            enter.assertHasClickAction()
        } finally { RuntimeEnvironment.setFontScale(1f) }
    }

    @Test fun largeTypeAndReaderControlsOnNarrowScreen() {
        RuntimeEnvironment.setFontScale(1.55f)
        try {
            ui.activityRule.scenario.recreate()
            ui.runOnIdle {
                val config = ui.activity.resources.configuration
                assertTrue(config.screenWidthDp in 1..320)
                assertTrue(config.fontScale > 1.45f)
            }
            openFixture("小屏.txt", ("第一章 小屏幕\n" + "风从桥那头轻轻吹了过来。".repeat(70)).toByteArray())
            waitFor { page() != null }
            ui.onNodeWithTag("readerPage").performTouchInput { swipeLeft() }
            waitFor { model.position.offset > 0 && page() != null }
            val before = ui.runOnIdle { model.position }
            tapPage()
            listOf("目录", "书签", "排版", "搜索", "词条", "收起").forEach {
                ui.onNodeWithText(it).assertIsDisplayed().assertHasClickAction()
            }
            ui.onNodeWithContentDescription("回到书架").assertIsDisplayed()
            click("排版")
            ui.onNodeWithContentDescription("关闭面板").assertIsDisplayed().performClick()
            waitFor { model.panel == null }
            click("词条")
            ui.onNodeWithText("新建词条").assertIsDisplayed()
            ui.onNodeWithContentDescription("关闭面板").performClick()
            ui.runOnIdle { assertEquals(before, model.position) }
            ui.onNodeWithContentDescription("回到书架").performClick()
            ui.onNodeWithContentDescription("导入书籍").assertIsDisplayed()
            ui.onNodeWithContentDescription("设置").performClick()
            ui.onNodeWithText("导出备份").assertIsDisplayed()
            ui.onNodeWithText("恢复备份").assertIsDisplayed()
        } finally { RuntimeEnvironment.setFontScale(1f) }
    }
}
