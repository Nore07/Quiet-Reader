package com.nore07.quietreader

import org.junit.Assert.*
import org.junit.Test

class ReadingTest {
    private val doc = Document(chapters = listOf(Chapter("甲", "甲".repeat(400)), Chapter("乙", "乙".repeat(100))))

    @Test fun chapterSliderIsNotWholeBookProgress() {
        assertEquals(0.8f, doc.totalProgress(Position(1, 0)), 0.001f)
        assertEquals(0.9f, doc.totalProgress(Position(1, 50)), 0.001f)
        assertEquals(1f, doc.totalProgress(Position(1, 50), lastPage = true), 0f)
        assertEquals(Position(1, 99), doc.clamp(Position(999, 500)))
        assertEquals(Position(0, 0), doc.clamp(Position(-1, -2)))
    }

    @Test fun largeUnbrokenTextKeepsSupplementaryCharacters() {
        val text = "a𠀀👩".repeat(10000)
        val chunks = chunkBounds(text, 2048)
        assertEquals(0, chunks.first())
        assertEquals(text.length, chunks.last())
        for (i in 1 until chunks.size) {
            assertTrue(chunks[i] > chunks[i-1])
            assertFalse(text[chunks[i]-1].isHighSurrogate())
            assertTrue(chunks[i]-chunks[i-1] <= 2048)
        }
    }

    @Test fun lineRangesCoverEveryCharacterAndKeepOriginalAnchors() {
        val edges = pageBreaks(
            lineStarts = intArrayOf(0,15,28,41,67,96),
            lineTops = intArrayOf(0,21,43,73,180,198),
            viewport = 70
        )
        assertArrayEquals(intArrayOf(0,28,41,67,96), edges)
        assertEquals(0, segmentAt(edges, 27))
        assertEquals(1, segmentAt(edges, 28))
        assertEquals(3, segmentAt(edges, 96))
    }

    @Test fun quoteRecoveryDisambiguatesIdenticalLines() {
        val old = "旧序\n第二章\n小舟来了。这是船长。\n次日\n小舟来了。这是客人。"
        val at = old.lastIndexOf("小舟")
        val new = "新序很长很长\n" + old
        assertEquals(new.lastIndexOf("小舟"), relocate(new, at, old.drop(at).take(36)))
        assertEquals(at, relocate(old, at, old.drop(at).take(36)))
    }
}
