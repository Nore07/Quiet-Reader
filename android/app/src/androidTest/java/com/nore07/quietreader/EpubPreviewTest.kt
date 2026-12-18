package com.nore07.quietreader

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class EpubPreviewTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()

    private fun book(data: ByteArray, checkBook: (File) -> Unit) {
        check(context.packageName.endsWith(".qa"))
        val file = File.createTempFile("preview", ".epub", context.cacheDir)
        try {
            file.writeBytes(data)
            checkBook(file)
        } finally { file.delete() }
    }

    private fun picture(): ByteArray {
        val image = Bitmap.createBitmap(900, 1350, Bitmap.Config.ARGB_8888)
        image.eraseColor(Color.rgb(42, 103, 152))
        return ByteArrayOutputStream().use {
            image.compress(Bitmap.CompressFormat.PNG, 98, it)
            image.recycle()
            it.toByteArray()
        }
    }

    private fun minimal(manifest: String, guide: String = "", coverPage: String = ""): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zip ->
            fun entry(name: String, bytes: ByteArray) {
                zip.putNextEntry(ZipEntry(name))
                zip.write(bytes)
                zip.closeEntry()
            }
            entry("META-INF/container.xml", """<container><rootfile full-path="Book/a.opf"/></container>""".toByteArray())
            entry("Book/a.opf", """<package><metadata/><manifest>$manifest</manifest>$guide</package>""".toByteArray())
            entry("Book/img/real art.png", picture())
            entry("Book/text/cover.xhtml", coverPage.toByteArray())
        }
        return out.toByteArray()
    }

    @Test fun epub2And3UseActualArtAtThumbnailSize() {
        for (v in 2..3) book(EpubFixture.create(v, picture = picture())) { file ->
            val cover = requireNotNull(EpubBook.preview(file))
            assertTrue(cover.width in 80..200)
            assertTrue(cover.height in 120..300)
            assertEquals(Color.rgb(42, 103, 152), cover.getPixel(20, 20))
            assertEquals("OPS/images/light.png", EpubBook.read(file).cover)
        }
    }

    @Test fun readsOnlyCoverMetadataEvenWithoutChaptersAndSupportsWrappedCovers() {
        val image = """<item id="art" href="img/real%20art.png" media-type="image/png"/>"""
        val direct = image.replace("/>", """ properties="other cover-image"/>""")
        book(minimal(direct)) { file ->
            assertNotNull(EpubBook.preview(file))
            assertThrows(IllegalArgumentException::class.java) { EpubBook.read(file) }
        }
        val page = """<item id="cover" href="text/cover.xhtml" media-type="application/xhtml+xml"/>"""
        val guide = """<guide><reference type="cover" href="text/cover.xhtml"/></guide>"""
        val html = """<html><body><svg><image xlink:href="../img/real%20art.png"/></svg></body></html>"""
        book(minimal(image + page, guide, html)) { assertNotNull(EpubBook.preview(it)) }
        book(minimal(image)) { assertNull(EpubBook.preview(it)) }
        book(minimal(image + page, guide, html.replace("../img", "https://example.invalid/img"))) {
            assertNull(EpubBook.preview(it))
        }
    }

    @Test fun unreadableCoverOrArchiveFallsBackWithoutChangingTheBook() {
        for (data in listOf("not a zip".toByteArray(), EpubFixture.create(3, picture = byteArrayOf(1, 2)),
            EpubFixture.create(2, extra = mapOf("META-INF/encryption.xml" to byteArrayOf(0))))) {
            book(data) { file ->
                assertNull(EpubBook.preview(file))
                assertArrayEquals(data, file.readBytes())
            }
        }
    }
}
