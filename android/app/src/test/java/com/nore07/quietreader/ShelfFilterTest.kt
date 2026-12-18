package com.nore07.quietreader

import java.io.IOException
import org.junit.Assert.*
import org.junit.Test

class ShelfFilterTest {
    private fun file(key: String, bytes: Long?, name: String = "新月.txt") = requireNotNull(
        classify(ScanFile(key, "local", name, "书籍", bytes))
    )

    private fun report(vararg books: FoundBook) =
        ScanReport(books.toList(), ScanProgress(3, books.size, 1), ScanEnd.Complete)

    @Test fun checksOnlyPlausibleCopiesAndNeverGuessesFromNameOrSize() {
        val source = report(file("copy", 24, "重命名.epub"), file("edition", 24), file("pdf", null, "新月.pdf"),
            file("new", 27), file("empty", 0), file("big", Library.MAX_BYTES.toLong() + 1))
        val checked = mutableMapOf<String, Long>()
        val result = source.excludingShelf(mapOf("shelved" to 24L)) { f, limit ->
            checked[f.key] = limit
            if (f.key == "edition") "different" else "shelved"
        }
        assertEquals(mapOf("copy" to 24L, "edition" to 24L, "pdf" to 24L), checked)
        assertEquals(listOf("edition", "new", "empty", "big"), result.files.map { it.file.key })
        assertEquals(2, result.hidden)
        assertEquals(ScanProgress(3, 4, 1), result.progress)
        assertTrue(result.unverified.isEmpty())
        assertEquals(6, source.files.size)
        assertSame(source, source.excludingShelf(emptyMap()) { _, _ -> error("no shelf") })
    }

    @Test fun interruptedCheckAndDeniedFilesDoNotSilentlyLoseResults() {
        val source = report(file("known", 10), file("denied", 10), file("lost", 10),
            file("stop", 10), file("later", 10), file("new", 99))
        var stop = false
        val result = source.excludingShelf(mapOf("known" to 10L), stopped = { stop }) { book, _ ->
            when (book.key) {
                "known" -> "known"
                "denied" -> throw SecurityException()
                "lost" -> throw IOException()
                "stop" -> { stop = true; null }
                else -> error("Should not read this file")
            }
        }
        assertEquals(ScanEnd.Stopped, result.end)
        assertEquals(1, result.hidden)
        assertEquals(setOf("denied", "lost", "stop", "later"), result.unverified)
        assertEquals(5, result.files.size)
        assertEquals(5, result.progress.matches)
        val retry = result.withoutKeys(setOf("denied", "missing"))
        assertEquals(2, retry.hidden)
        assertEquals(setOf("lost", "stop", "later"), retry.unverified)
    }

    @Test fun unknownLengthsStayWithinTheFormatLimitAndKeepPreviousScanLimit() {
        val source = report(file("txt", null), file("pdf", null, "书.pdf")).copy(end = ScanEnd.Limit)
        val result = source.excludingShelf(mapOf("large" to 70_000_000L)) { f, max ->
            assertEquals(if (f.key == "txt") Library.MAX_BYTES.toLong() else 70_000_000L, max)
            null
        }
        assertEquals(ScanEnd.Limit, result.end)
        assertEquals(source.files, result.files)
    }
}
