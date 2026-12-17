package com.nore07.quietreader

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.nio.file.Files

@RunWith(AndroidJUnit4::class)
class EpubTest {
    private val app = ApplicationProvider.getApplicationContext<Context>()
    private fun library(test: (Library) -> Unit) {
        check(app.packageName.endsWith(".qa"))
        val dir = Files.createTempDirectory(app.cacheDir.toPath(), "epub").toFile()
        val db = Room.inMemoryDatabaseBuilder(app, ReaderDatabase::class.java).allowMainThreadQueries().build()
        try { test(Library(dir, db)) } finally { db.close(); dir.deleteRecursively() }
    }

    @Test fun chineseEpub2And3KeepNestedTocImageNotesAndSecondOccurrence() = library { lib ->
        for (version in 2..3) {
            val book = lib.importBook("新书.epub", EpubFixture.create(version).inputStream())
            val doc = book.doc
            val chapter = doc.chapters.first()
            assertEquals(if (version == 2) "潮声入夜" else "云间邮局", book.book.title)
            assertEquals("云渡", book.book.author)
            assertEquals("OPS/images/light.png", book.book.cover)
            assertEquals(2, doc.chapters.size)
            assertEquals(listOf(0, 1, 0), doc.contents.map { it.depth })
            assertEquals("水边的灯", doc.contents[1].title)
            assertTrue(chapter.text.startsWith("水边的灯", doc.contents[1].position.offset))
            val image = chapter.images.single()
            assertEquals(book.book.cover, image.path)
            assertTrue(image.offset < chapter.links.single().start)
            val note = requireNotNull(doc.follow(chapter.links.single().target))
            assertEquals(1, note.chapter)
            assertTrue(doc.chapters[1].text.startsWith("注一", note.offset))
            val second = Position(0, chapter.text.lastIndexOf(EpubFixture.sentence))
            assertNotEquals(chapter.text.indexOf(EpubFixture.sentence), second.offset)
            assertEquals(second, doc.follow(doc.chapters[1].links.single().target))
            lib.save(book.book.id, doc, second)
            val again = lib.load(book.book.id)
            assertEquals("OPS/text/main.xhtml", again.book.resource)
            assertEquals(second, again.book.positionIn(again.doc))
            assertEquals(second, again.book.copy(chapter = 1).positionIn(again.doc))
            val bitmap = EpubImages.decode(lib.file(book.book.id), image.path, 160, 240)
            assertNotNull(bitmap)
            assertTrue(bitmap!!.width <= 160 && bitmap.height <= 240)
        }
    }

    @Test fun mixedLayoutRetainsBothIllustrationsAndReflowableNotes() = library { lib ->
        val doc = lib.importBook("hybrid.epub", EpubFixture.create(3, mixed = true).inputStream()).doc
        assertTrue(doc.mixedLayout)
        assertEquals(2, doc.chapters.size)
        assertEquals(1, doc.chapters[0].images.size)
        assertTrue(doc.chapters[1].text.contains("回到原文"))
    }

    @Test fun badOrUnsupportedPublicationsLeaveNoRecords() = library { lib ->
        val bad = listOf(
            byteArrayOf(1, 2, 3),
            EpubFixture.create(3, mapOf("META-INF/encryption.xml" to "cipher".toByteArray())),
            EpubFixture.create(3, metadata = """<meta property="rendition:layout">pre-paginated</meta>"""),
            EpubFixture.create(3, mapOf("huge.txt" to ByteArray(1024 * 1024 * 2))),
            EpubFixture.create(2, mapOf("hidden\\book" to byteArrayOf(1)))
        )
        bad.forEach { bytes ->
            val e = assertThrows(IllegalArgumentException::class.java) { lib.importBook("x.epub", bytes.inputStream()) }
            assertFalse(e.message.isNullOrBlank())
        }
        assertTrue(lib.db.books().records().isEmpty())
    }

    @Test fun remoteAndUnsafeEmbeddedResourcesCannotLeaveTheBook() = library { lib ->
        val body = """<section><p>一　段</p><a href="https://example.invalid/">外部</a>
            <img src="//example.invalid/a" alt="灯"/><script>绝不执行</script>
            <img src="../../../../private"/><img src="data:image/png;base64,xxx"/>
            <p style="display:none">不应显示</p><p>末尾</p></section>"""
        val doc = lib.importBook("safe.epub", EpubFixture.create(3, body = body).inputStream()).doc
        val c = doc.chapters.first()
        assertTrue(c.text.contains("外部"))
        assertFalse(c.text.contains("绝不执行") || c.text.contains("不应显示"))
        assertTrue(c.links.isEmpty() && c.images.isEmpty())
        assertNull(bookPath("OPS/sub/a", "%2e%2e/%2e%2e/%2e%2e/file"))
        assertNull(bookPath("OPS/sub/a", "file:///data/app"))
        assertEquals("OPS/天+空.jpg", bookPath("OPS/sub/a", "../%E5%A4%A9+%E7%A9%BA.jpg"))
    }
}
