package com.nore07.quietreader

import android.content.Context
import android.os.Bundle
import androidx.compose.ui.unit.IntSize
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.nio.file.Files

/** Opt-in on-device corpus, restricted to numeric temporary copies in QA's private cache. */
@RunWith(AndroidJUnit4::class)
class LocalBookTest {
    @Test fun importPaginateAndReloadWithoutExportingContent() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        check(context.packageName.endsWith(".qa"))
        val token = InstrumentationRegistry.getArguments().getString("samples")
        val samples = if (token != null) {
            require(Regex("qrSamples[A-Za-z0-9]{6}").matches(token))
            val folder = File(context.cacheDir, token)
            check(folder.canonicalFile.parentFile == context.cacheDir.canonicalFile)
            folder.listFiles().orEmpty().filter { it.name.matches(Regex("[1-9][.]epub")) &&
                it.canonicalFile.parentFile == folder.canonicalFile }.sortedBy { it.name }.also { require(it.isNotEmpty()) }
        } else listOf(null)
        var failures = 0
        samples.forEachIndexed { index, input ->
            val folder = Files.createTempDirectory(context.cacheDir.toPath(), "isolated").toFile()
            val db = Room.inMemoryDatabaseBuilder(context, ReaderDatabase::class.java).allowMainThreadQueries().build()
            var stage = "import"
            try {
                val lib = Library(folder, db)
                val loaded = lib.importBook("sample.epub", input?.inputStream() ?: EpubFixture.create(3).inputStream())
                val doc = loaded.doc
                stage = "layout"
                val points = listOf(0, doc.chapters.size / 2, doc.chapters.lastIndex).distinct()
                for (number in points) {
                    val c = doc.chapters[number]
                    val bounds = chunkBounds(c.text)
                    val metrics = PageMetrics(IntSize(960, 1800), Appearance(), 54f, 18)
                    val layout = paginate(c, 0, bounds[1], metrics, loaded.source)
                    assertTrue(layout.edges.size >= 2)
                    val contents = layout.contents(0)
                    if (contents.hasImages()) contents.materializeImages()
                }
                stage = "resume"
                val point = doc.withinChapter(doc.chapters.size / 2, .55f)
                lib.save(loaded.book.id, doc, point)
                val reloaded = lib.load(loaded.book.id)
                check(point == reloaded.book.positionIn(reloaded.doc))
                if (input != null) report("sample " + (index + 1) + " OK, sections=" + points.size +
                    ", cover=" + doc.cover.isNotEmpty() + ", nested=" + doc.contents.any { it.depth > 0 })
            } catch (e: Exception) {
                if (input == null) throw e
                failures++
                val hint = e.message.orEmpty()
                val reason = when {
                    "加密" in hint -> "encrypted"
                    "固定" in hint -> "fixed-layout"
                    "超过" in hint || "上限" in hint -> "too large"
                    "路径" in hint -> "paths"
                    else -> e.javaClass.simpleName
                }
                report("sample " + (index + 1) + " failed during $stage: $reason")
            } finally {
                db.close()
                folder.deleteRecursively()
                input?.delete()
            }
        }
        samples.firstOrNull()?.parentFile?.delete()
        assertEquals(0, failures)
    }

    private fun report(message: String) {
        InstrumentationRegistry.getInstrumentation().sendStatus(0, Bundle().apply {
            putString("stream", "\n$message\n")
        })
    }
}
