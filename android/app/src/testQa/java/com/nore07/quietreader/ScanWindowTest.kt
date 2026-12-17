package com.nore07.quietreader

import android.provider.DocumentsContract
import androidx.compose.ui.test.*
import androidx.compose.ui.unit.dp
import com.nore07.quietreader.TreeFixtures.Entry
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [31], qualifiers = "zh-rCN-w568dp-h320dp-land-xhdpi")
class ScanWindowTest : ReaderDriver() {
    @Test fun sourceGroupsRemainScrollableInLandscape() {
        val app = ui.activity.application
        check(app.packageName.endsWith(".qa"))
        val uri = DocumentsContract.buildTreeDocumentUri(app.packageName + ".scanfixtures", "root")
        TreeFixtures.entries = listOf(
            Entry("root", "", "本机"), Entry("one", "root", "WeChat"), Entry("two", "root", "Download"),
            Entry("a", "one", "《岸边》.txt", "故事甲".toByteArray()),
            Entry("b", "two", "《窗外》.txt", "故事乙".toByteArray())
        )
        try {
            val scan = ui.activity.scan
            ui.runOnIdle { scan.show() }
            waitFor { !scan.loading }
            ui.runOnIdle { scan.addFolder(uri, true) }
            waitFor { scan.stage == ScanStage.Results || (!scan.loading && scan.message.isNotEmpty()) }
            assertEquals(2, ui.runOnIdle { scan.report.files.size })
            click("按来源")
            ui.onNodeWithTag("scanResults").assertHeightIsAtLeast(90.dp)
                .performScrollToNode(hasText("《窗外》.txt"))
            ui.onNodeWithText("《窗外》.txt").assertIsDisplayed().performClick()
            ui.onNodeWithTag("scanAdd").assertIsDisplayed().assertIsEnabled()
            assertEquals(1, ui.runOnIdle { scan.selected.size })
        } finally { TreeFixtures.entries = emptyList() }
    }
}
