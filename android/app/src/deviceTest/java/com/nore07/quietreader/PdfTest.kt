package com.nore07.quietreader

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.pdf.PdfDocument
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.IntSize
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.ByteArrayOutputStream
import java.nio.file.Files

object PdfFixture {
    fun make(pages: Int = 20): ByteArray {
        val scan = Bitmap.createBitmap(360, 540, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(scan)
        canvas.drawColor(Color.rgb(238, 225, 203))
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(36, 62, 62) }
        canvas.drawCircle(184f, 200f, 77f, paint)
        paint.textSize = 21f
        canvas.drawText("远山 · 影印页", 112f, 363f, paint)
        val pdf = PdfDocument()
        return try {
            repeat(pages) { i ->
                val page = pdf.startPage(PdfDocument.PageInfo.Builder(360, 540, i + 1).create())
                if (i % 2 == 1 || pages >= 300) {
                    page.canvas.drawBitmap(scan, 0f, 0f, paint)
                } else {
                    page.canvas.drawText("静读 · 文字原页", 52f, 156f, paint)
                    page.canvas.drawRect(40f, 202f, 320f, 205f, paint)
                }
                if (pages < 300) page.canvas.drawText("第 " + (i + 1) + " 页", 149f, 480f, paint)
                pdf.finishPage(page)
            }
            ByteArrayOutputStream().use { out -> pdf.writeTo(out); out.toByteArray() }
        } finally { pdf.close(); scan.recycle() }
    }
}

@RunWith(AndroidJUnit4::class)
class PdfTest {
    @Test fun renderOriginalAndScanOnDemandAndRestorePageTwelve() {
        val app = ApplicationProvider.getApplicationContext<Context>()
        check(app.packageName.endsWith(".qa"))
        val dir = Files.createTempDirectory(app.cacheDir.toPath(), "pdf").toFile()
        val db = Room.inMemoryDatabaseBuilder(app, ReaderDatabase::class.java).allowMainThreadQueries().build()
        try {
            val library = Library(dir, db)
            assertThrows(IllegalArgumentException::class.java) { library.importBook("bad.pdf", "%PDF-x".byteInputStream()) }
            val testBundled = androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().context
            val reason = assertThrows(IllegalArgumentException::class.java) {
                library.importBook("locked.pdf", testBundled.assets.open("locked.pdf"))
            }
            assertTrue(reason.message.orEmpty().contains("密码"))
            assertTrue(db.books().records().isEmpty())
            val loaded = library.importBook("两类.pdf", PdfFixture.make().inputStream())
            assertEquals(20, loaded.doc.chapters.size)
            val size = IntSize(660, 960)
            val textPage = PdfBook.render(loaded.source, 0, size, PdfView())
            val imagePage = PdfBook.render(loaded.source, 1, size, PdfView())
            assertTrue(textPage.width > 0 && textPage.height > 0)
            assertNotEquals(textPage.getPixel(330, 370), imagePage.getPixel(330, 370))
            val p = Position(11)
            library.save(loaded.book.id, loaded.doc, p)
            val note = Bookmark.at(loaded, p).copy(note = "第十二页")
            library.putBookmark(note)
            assertEquals(p, library.load(loaded.book.id).book.positionIn(loaded.doc))
            assertEquals(p, db.notes().list(loaded.book.id).single().positionIn(loaded.doc))
            assertEquals(.6f, loaded.doc.totalProgress(p), .001f)
            val zoomed = PdfView().transform(2f, Offset.Zero, Offset(330f, 480f), size, 2f / 3)
            assertEquals(2f, zoomed.zoom, .001f)
            val moved = zoomed.transform(1f, Offset(1000f, 0f), Offset.Zero, size, 2f / 3)
            assertTrue(moved.pan.x in 100f..330f)
            assertTrue(PdfBook.cacheBytes <= PdfBook.MAX_CACHE)
        } finally {
            db.close()
            dir.deleteRecursively()
        }
    }
}
