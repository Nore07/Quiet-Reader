package com.nore07.quietreader

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.provider.DocumentsContract
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.test.*
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.nore07.quietreader.TreeFixtures.Entry
import java.io.ByteArrayOutputStream
import java.nio.file.Files
import java.util.concurrent.CountDownLatch
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

/** Distinct original test covers make it possible to catch recycled-row and descriptor mix-ups. */
@RunWith(AndroidJUnit4::class)
class ScanCoverFlowTest : ReaderDriver() {
    private val scan get() = ui.activity.scan
    private fun paintCover(canvas: Canvas, title: String, sky: Int, water: Int) {
        canvas.drawColor(sky)
        val ink = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(255, 219, 152) }
        canvas.drawCircle(260f, 244f, 62f, ink)
        ink.color = water
        canvas.drawPath(Path().apply {
            moveTo(0f, 258f)
            cubicTo(115f, 251f, 194f, 395f, 360f, 233f)
            lineTo(360f, 540f); lineTo(0f, 540f); close()
        }, ink)
        ink.color = Color.rgb(255, 242, 215)
        ink.textSize = 61f
        ink.typeface = Typeface.DEFAULT_BOLD
        canvas.drawText(title, 40f, 106f, ink)
        ink.strokeWidth = 4f
        canvas.drawLine(42f, 141f, 103f, 141f, ink)
        for (i in 0..6) canvas.drawLine(220f + i * 4, 361f + i * 13, 291f - i * 3, 361f + i * 13, ink)
    }

    private fun art(title: String, sky: Int, water: Int): ByteArray {
        val bitmap = Bitmap.createBitmap(360, 540, Bitmap.Config.ARGB_8888)
        paintCover(Canvas(bitmap), title, sky, water)
        return ByteArrayOutputStream().use {
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)
            bitmap.recycle()
            it.toByteArray()
        }
    }

    private fun illustratedPdf(): ByteArray {
        val pdf = PdfDocument()
        try {
            val first = pdf.startPage(PdfDocument.PageInfo.Builder(360, 540, 1).create())
            paintCover(first.canvas, "山下", Color.rgb(193, 85, 47), Color.rgb(104, 42, 37))
            pdf.finishPage(first)
            val second = pdf.startPage(PdfDocument.PageInfo.Builder(360, 540, 2).create())
            second.canvas.drawColor(Color.GRAY)
            pdf.finishPage(second)
            return ByteArrayOutputStream().use { pdf.writeTo(it); it.toByteArray() }
        } finally { pdf.close() }
    }

    private fun visiblePreview(name: String) = ui.onNodeWithTag("scanArt:$name", useUnmergedTree = true)
    private fun waitForArt(name: String) {
        ui.waitUntil(12_000) {
            ui.onAllNodesWithTag("scanArt:$name", useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
        }
        visiblePreview(name).assertIsDisplayed()
    }

    @Test fun previewsVisibleBooksBeforeImportAndKeepsSelectionWhenSorted() {
        val app = ui.activity.application as QuietApplication
        check(app.packageName.endsWith(".qa"))
        val before = app.database.books().records()
        val root = DocumentsContract.buildTreeDocumentUri(app.packageName + ".scanfixtures", "collection")
        val ocean = art("潮声", Color.rgb(40, 108, 156), Color.rgb(23, 50, 76))
        val grove = art("松间", Color.rgb(40, 127, 87), Color.rgb(19, 57, 46))
        TreeFixtures.entries = listOf(
            Entry("collection", "", "电子书"),
            Entry("ocean", "collection", "潮声入夜.epub", EpubFixture.create(3, picture = ocean)),
            Entry("paper", "collection", "《山下》.pdf", illustratedPdf()),
            Entry("grove", "collection", "《松间》.txt", "正文应在点击确认加入后才被打开".toByteArray()),
            Entry("leaf", "collection", "《松间》.png", grove, "image/png"),
            Entry("misc", "collection", "《往事》.txt", "未选".toByteArray()),
            Entry("broken", "collection", "未完成.epub", byteArrayOf()),
            Entry("unknown", "collection", "其他照片.png", ocean, "image/png")
        ) + (1..14).map { Entry("paper$it", "collection", "资料$it.pdf", byteArrayOf(1, 2)) }
        TreeFixtures.opened.clear()
        val style = ui.runOnIdle { model.appearance }
        val oldPreference = ui.runOnIdle { scan.showCovers }
        val oldFilter = ui.runOnIdle { scan.hideShelved }
        try {
            ui.runOnIdle {
                model.changeStyle(Appearance())
                scan.enableShelfFilter(false)
                scan.show()
            }
            waitFor { !scan.loading }
            if (!oldPreference) ui.onNodeWithText("显示封面").performScrollTo().performClick()
            ui.capture("covers-setup")
            ui.runOnIdle { scan.addFolder(root, true) }
            waitFor { scan.stage == ScanStage.Results }
            waitForArt("潮声入夜.epub")
            waitForArt("《山下》.pdf")
            waitForArt("《松间》.txt")
            val blue = visiblePreview("潮声入夜.epub").captureToImage().toPixelMap()
            val red = visiblePreview("《山下》.pdf").captureToImage().toPixelMap()
            val green = visiblePreview("《松间》.txt").captureToImage().toPixelMap()
            assertTrue(blue[blue.width / 2, blue.height / 3].blue > .5f)
            assertTrue(red[red.width / 2, red.height / 3].red > .6f)
            assertTrue(green[green.width / 2, green.height / 3].green > .4f)
            visiblePreview("《往事》.txt").assertDoesNotExist()
            assertTrue(ui.runOnIdle { scan.selected.isEmpty() })
            assertFalse(TreeFixtures.opened.any { it in setOf("paper9", "grove", "misc", "unknown", "broken") })
            ui.capture("covers-list")
            ui.onNodeWithText("潮声入夜.epub").performClick()
            click("按来源")
            waitFor { scan.selected.size == 1 }
            ui.runOnIdle { model.changeStyle(Appearance(Paper.Night)) }
            waitForArt("潮声入夜.epub")
            ui.capture("covers-night")
            ui.onNodeWithTag("scanQuery").performTextInput("松间")
            ui.waitUntil(5_000) { ui.onAllNodesWithText("潮声入夜.epub").fetchSemanticsNodes().isEmpty() }
            waitForArt("《松间》.txt")
            ui.onNodeWithTag("scanQuery").performTextClearance()
            click("推荐优先")
            waitForArt("潮声入夜.epub")
            assertEquals(1, TreeFixtures.opened.count { it == "ocean" })
            assertEquals(1, TreeFixtures.opened.count { it == "leaf" })
            assertEquals(1, TreeFixtures.opened.count { it == "paper" })
            assertEquals(before, app.database.books().records())
            ui.onNodeWithTag("scanAdd").performClick()
            click("确认加入")
            waitFor { scan.stage == ScanStage.Summary }
            assertEquals(0, ui.runOnIdle { scan.batch.failures.size })
            assertEquals(2, TreeFixtures.opened.count { it == "ocean" })
            assertFalse(TreeFixtures.opened.contains("grove"))
        } finally {
            ui.runOnIdle {
                model.changeStyle(style)
                scan.enableCovers(oldPreference)
                scan.enableShelfFilter(oldFilter)
                scan.leave(true)
            }
            TreeFixtures.entries = emptyList()
            TreeFixtures.opened.clear()
        }
    }

    @Test fun selectedSidecarAndPdfReturnAsBoundCoversWithoutReopeningTheScanTree() {
        val app = ui.activity.application as QuietApplication
        val root = DocumentsContract.buildTreeDocumentUri(app.packageName + ".scanfixtures", "collection")
        val grove = art("松间", Color.rgb(40, 127, 87), Color.rgb(19, 57, 46))
        val epub = EpubFixture.create(3, picture = art("海风", Color.rgb(40, 108, 156), Color.rgb(23, 50, 76)))
        val pdf = illustratedPdf()
        val txt = "山风吹进一间松木小屋。".toByteArray()
        fun id(bytes: ByteArray) = java.security.MessageDigest.getInstance("SHA-256").apply { update(bytes) }.bookId()
        TreeFixtures.entries = listOf(
            Entry("collection", "", "电子书"),
            Entry("epub", "collection", "海风.epub", epub),
            Entry("pdf", "collection", "山下.pdf", pdf),
            Entry("txt", "collection", "松间.txt", txt),
            Entry("image", "collection", "松间.png", grove, "image/png")
        )
        TreeFixtures.opened.clear()
        val old = ui.runOnIdle { scan.showCovers to scan.hideShelved }
        try {
            ui.runOnIdle {
                model.closeBook()
                model.changeStyle(Appearance(paper = Paper.White))
                scan.enableShelfFilter(false)
                scan.enableCovers(true)
                scan.show()
            }
            waitFor { !scan.loading }
            ui.runOnIdle { scan.addFolder(root, true) }
            waitFor { scan.stage == ScanStage.Results }
            ui.runOnIdle { scan.toggle(scan.report.files) }
            waitFor { scan.selected.size == 3 }
            ui.onNodeWithTag("scanAdd").performClick()
            ui.onNodeWithText("保存 TXT 同名封面缩略图").assertIsOff().performClick()
            click("确认加入")
            waitFor { scan.stage == ScanStage.Summary }
            ui.runOnIdle { assertTrue(scan.batch.failures.isEmpty()) }
            val volumes = listOf(epub to "海风", pdf to "山下", txt to "松间")
            volumes.forEach { (bytes, title) -> app.library.editBook(id(bytes), title, "装帧样书", false) }
            TreeFixtures.entries = emptyList()
            TreeFixtures.opened.clear()
            ui.runOnIdle { scan.leave(true) }
            ui.waitUntil(5000) { ui.onAllNodesWithText("装帧样书").fetchSemanticsNodes().isNotEmpty() }
            ui.onNodeWithText("装帧样书").performScrollTo().performClick()
            val pixels = volumes.map { (bytes, _) ->
                val tag = "shelfArt-" + id(bytes)
                ui.waitUntil(12000) { ui.onAllNodesWithTag(tag, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }
                ui.onNodeWithTag(tag, useUnmergedTree = true).assertIsDisplayed().captureToImage().toPixelMap()
            }
            ui.capture("bookcase-originals")
            assertTrue(pixels[0].let { it[it.width / 2, it.height / 3].blue > .5f })
            assertTrue(pixels[1].let { it[it.width / 2, it.height / 3].red > .6f })
            assertTrue(pixels[2].let { it[it.width / 2, it.height / 3].green > .4f })
            assertTrue(TreeFixtures.opened.isEmpty())
        } finally {
            ui.runOnIdle {
                scan.enableCovers(old.first)
                scan.enableShelfFilter(old.second)
                scan.leave(true)
                model.changeStyle(Appearance())
            }
            TreeFixtures.entries = emptyList()
            TreeFixtures.opened.clear()
        }
    }

    @Test fun cancelledStreamReleasesTheNextPreviewAndAllTemporaryFiles() {
        val app = ui.activity.application as QuietApplication
        check(app.packageName.endsWith(".qa"))
        val storage = ScanStorage(app)
        val root = DocumentsContract.buildTreeDocumentUri(app.packageName + ".scanfixtures", "stream")
        val gate = CountDownLatch(1)
        val ocean = art("潮声", Color.BLUE, Color.DKGRAY)
        val epub = EpubFixture.create(3, picture = ocean)
        TreeFixtures.entries = listOf(
            Entry("stream", "", "流式目录"),
            Entry("slow", "stream", "等待.epub", epub, pipe = true, waitFor = gate),
            Entry("book", "stream", "潮声.epub", epub, pipe = true),
            Entry("page", "stream", "山下.pdf", illustratedPdf(), pipe = true),
            Entry("bad", "stream", "破损.epub", byteArrayOf(3), pipe = true),
            Entry("note", "stream", "潮声.txt", byteArrayOf(1)),
            Entry("image", "stream", "潮声.png", ocean, "image/png", pipe = true)
        )
        TreeFixtures.opened.clear()
        fun temporaryFiles() = app.cacheDir.list().orEmpty().filter { it.startsWith("scan-preview-") }.toSet()
        val before = temporaryFiles()
        try {
            val books = storage.scan(listOf(storage.tree(root)), ScanFormat.all, android.os.CancellationSignal()) {}
                .files.associateBy { it.file.name }
            val previews = ScanCovers(app)
            runBlocking {
                val slow = launch { previews.load(books.getValue("等待.epub")) }
                try {
                    withTimeout(4_000) { while (temporaryFiles() == before) delay(10) }
                    slow.cancel()
                    val cover = withTimeoutOrNull(2_000) { previews.load(books.getValue("潮声.epub")) }
                    assertNotNull("A cancelled pipe must not block other covers", cover)
                } finally { gate.countDown() }
                slow.join()
                assertNotNull(previews.load(books.getValue("山下.pdf")))
                assertNotNull(previews.load(books.getValue("潮声.txt")))
                repeat(2) { assertNull(previews.load(books.getValue("破损.epub"))) }
                assertEquals(1, TreeFixtures.opened.count { it == "bad" })
                assertFalse(TreeFixtures.opened.contains("note"))
                previews.clear()
                assertNotNull(previews.load(books.getValue("潮声.epub")))
                assertEquals(2, TreeFixtures.opened.count { it == "book" })
            }
            assertEquals(before, temporaryFiles())
        } finally {
            gate.countDown()
            TreeFixtures.entries = emptyList()
            TreeFixtures.opened.clear()
        }
    }

    @Test fun directStorageAndBrokenPreviewsStayIndependent() {
        val app = ui.activity.application as QuietApplication
        check(app.packageName.endsWith(".qa"))
        val root = Files.createTempDirectory(app.cacheDir.toPath(), "previews").toFile()
        try {
            val ocean = art("渡口", Color.BLUE, Color.BLACK)
            val original = EpubFixture.create(2, picture = ocean)
            root.resolve("渡口.epub").writeBytes(original)
            root.resolve("坏文件.epub").writeBytes(byteArrayOf(5, 3, 1))
            root.resolve("坏文件.pdf").writeBytes(byteArrayOf(1))
            root.resolve("首页.pdf").writeBytes(illustratedPdf())
            val storage = ScanStorage(app)
            val found = storage.scan(listOf(storage.volume(root, "本机")), ScanFormat.all, android.os.CancellationSignal()) {}
            val previews = ScanCovers(app)
            val images = runBlocking { found.files.associate { it.file.name to previews.load(it) } }
            assertNotNull(images["渡口.epub"])
            assertNotNull(images["首页.pdf"])
            assertNull(images["坏文件.epub"])
            assertNull(images["坏文件.pdf"])
            assertArrayEquals(original, root.resolve("渡口.epub").readBytes())
        } finally { root.deleteRecursively() }
    }
}
