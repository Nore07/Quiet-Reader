package com.nore07.quietreader

import org.junit.Assert.*
import org.junit.Test

class VerticalTextTest {
    @Test fun scrollIndexCoversEveryCharacterAndPreservesIllustrationsAndSurrogates() {
        val text = "山".repeat(1199) + "𠮷" + "海".repeat(145) + "\n" + "𠮷水\n".repeat(500)
        val art = "\uFFFC\n".repeat(10)
        val doc = Document(listOf(Chapter("上", text), Chapter("画", art,
            images = List(10) { Illustration(it * 2, "img$it", "图") }), Chapter("下", "尾声")))
        val blocks = flowBlocks(doc)
        for ((n, c) in doc.chapters.withIndex()) {
            val section = blocks.filter { it.chapter == n }
            assertEquals(c.text, section.joinToString("") { c.text.substring(it.start, it.end) })
            assertTrue(section.all { !c.text[it.start].isLowSurrogate() })
            assertTrue(section.all { b -> c.images.count { it.offset in b.start until b.end } <= 1 })
        }
        blocks.forEachIndexed { i, b ->
            assertEquals(i, blocks.indexFor(Position(b.chapter, b.start)))
            assertEquals(i, blocks.indexFor(Position(b.chapter, b.end - 1)))
        }
    }
}
