package com.nore07.quietreader

import android.os.CancellationSignal
import android.provider.DocumentsContract
import androidx.compose.ui.test.*
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.nore07.quietreader.TreeFixtures.Entry
import java.io.File
import java.nio.file.Files
import java.util.concurrent.CountDownLatch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ScanShelfDeviceTest : ReaderDriver() {
    @Test fun identicalEpubPdfAndTxtAreHiddenForBothStorageBackends() {
        val app = ui.activity.application as QuietApplication
        check(app.packageName.endsWith(".qa"))
        val root = Files.createTempDirectory(app.cacheDir.toPath(), "shelf-scan").toFile()
        val db = Room.inMemoryDatabaseBuilder(app, ReaderDatabase::class.java).build()
        try {
            val library = Library(File(root, "local"), db)
            val originals = File(root, "originals").apply { mkdir() }
            val files = mapOf(
                "移过位置.epub" to EpubFixture.create(3),
                "改了名字.pdf" to PdfFixture.make(2),
                "相同内容.txt" to "江边的灯塔亮了。".toByteArray()
            )
            for ((name, bytes) in files) {
                library.importBook("同名." + name.substringAfterLast('.'), bytes.inputStream())
                File(originals, name).writeBytes(bytes)
            }
            File(originals, "另一版.txt").writeText("江边的灯塔亮着。")
            val storage = ScanStorage(app)
            val shelf = library.shelfFiles()
            val records = db.books().records()
            assertEquals(3, shelf.size)
            val signal = CancellationSignal()
            fun filter(folder: ScanDirectory) = storage.scan(listOf(folder), ScanFormat.all, signal) {}
                .excludingShelf(shelf) { file, max -> storage.fingerprint(file, max, signal) }
            val direct = filter(storage.volume(originals, "本机"))
            assertEquals(3, direct.hidden)
            assertEquals(listOf("另一版.txt"), direct.files.map { it.file.name })
            for ((name, bytes) in files) assertArrayEquals(bytes, File(originals, name).readBytes())

            val uri = DocumentsContract.buildTreeDocumentUri(app.packageName + ".scanfixtures", "documents")
            TreeFixtures.opened.clear()
            TreeFixtures.entries = listOf(Entry("documents", "", "电子书")) + files.map { (name, bytes) ->
                Entry(name, "documents", name, bytes, pipe = true, reportedSize = null)
            } + listOf(
                Entry("denied", "documents", "授权已失效.txt", byteArrayOf(1), reportedSize = null, denied = true),
                Entry("other", "documents", "不同大小.txt", byteArrayOf(1)),
                Entry("larger", "documents", "超出候选大小.pdf", ByteArray(shelf.values.max().toInt() + 1),
                    pipe = true, reportedSize = null)
            )
            val streamed = filter(storage.tree(uri))
            assertEquals(3, streamed.hidden)
            assertEquals(setOf("授权已失效.txt", "不同大小.txt", "超出候选大小.pdf"), streamed.files.map { it.file.name }.toSet())
            assertTrue(streamed.unverified.single().endsWith(":denied"))
            assertFalse("other" in TreeFixtures.opened)
            assertEquals(records, db.books().records())
        } finally {
            TreeFixtures.entries = emptyList()
            TreeFixtures.opened.clear()
            db.close()
            root.deleteRecursively()
        }
    }

    @Test fun stopDuringShelfComparisonKeepsUnconfirmedFilesAndTheUserCanDisableTheCheck() {
        val app = ui.activity.application as QuietApplication
        check(app.packageName.endsWith(".qa"))
        val text = ("旅途的下一站" + System.nanoTime()).toByteArray()
        runBlocking(app.io) { app.library.importBook("旅途.txt", text.inputStream()) }
        val gate = CountDownLatch(1)
        val root = DocumentsContract.buildTreeDocumentUri(app.packageName + ".scanfixtures", "slow")
        TreeFixtures.entries = listOf(Entry("slow", "", "目录"),
            Entry("pipe", "slow", "慢速副本.txt", text, pipe = true, waitFor = gate))
        TreeFixtures.opened.clear()
        val old = ui.runOnIdle { ui.activity.scan.hideShelved }
        val covers = ui.runOnIdle { ui.activity.scan.showCovers }
        try {
            ui.runOnIdle {
                ui.activity.scan.enableCovers(false)
                ui.activity.scan.enableShelfFilter(true)
                ui.activity.scan.show()
            }
            waitFor { !ui.activity.scan.loading }
            ui.runOnIdle { ui.activity.scan.addFolder(root, true) }
            ui.waitUntil(5_000) { "pipe" in TreeFixtures.opened }
            click("停止并查看")
            ui.waitUntil(2_000) { ui.runOnIdle { ui.activity.scan.stage == ScanStage.Results } }
            val report = ui.runOnIdle { ui.activity.scan.report }
            assertEquals(ScanEnd.Stopped, report.end)
            assertEquals(1, report.unverified.size)
            ui.onNodeWithText("慢速副本.txt").assertIsDisplayed()
            gate.countDown()
            click("重新扫描")
            ui.onNodeWithText("隐藏已入架的书").performScrollTo().performClick()
            ui.activityRule.scenario.recreate()
            waitFor { ui.activity.scan.stage == ScanStage.Setup }
            assertFalse(ui.runOnIdle { ui.activity.scan.hideShelved })
            click("开始扫描")
            waitFor { ui.activity.scan.stage == ScanStage.Results }
            ui.onNodeWithText("慢速副本.txt").assertIsDisplayed()
            assertEquals(1, TreeFixtures.opened.size)
        } finally {
            gate.countDown()
            ui.runOnIdle {
                ui.activity.scan.enableCovers(covers)
                ui.activity.scan.enableShelfFilter(old)
                ui.activity.scan.leave(true)
            }
            TreeFixtures.entries = emptyList()
            TreeFixtures.opened.clear()
        }
    }
}
