package com.nore07.quietreader

import java.util.concurrent.CancellationException
import org.junit.Assert.*
import org.junit.Test

class ToolsTest {
    private val doc = Document(listOf(Chapter("出发", "公路 A+B\n陆行舟又名小舟也叫阿舟。"),
        Chapter("回程", "阿舟陆行舟小舟，公路 a+b")))

    @Test fun literalSearchReturnsContextInReadingOrderAndCanStop() {
        val hits = doc.findAll(SearchQuery("A+B"))
        assertEquals(2, hits.items.size)
        assertEquals(Position(0, 3), hits.items.first().position)
        assertTrue(hits.items.first().excerpt.contains("公路"))
        assertEquals(1, hits.items.last().position.chapter)
        assertTrue(doc.findAll(SearchQuery(" ")).items.isEmpty())
        assertEquals(2, doc.findAll(SearchQuery("小舟")).items.size)
        val all = doc.findAll(SearchQuery("陆行舟", listOf("阿舟", "小舟")))
        assertEquals(6, all.items.size)
        assertFalse(all.truncated)
        val limited = doc.findAll(SearchQuery("舟"), limit = 2)
        assertTrue(limited.truncated)
        assertEquals(2, limited.items.size)
        assertThrows(CancellationException::class.java) {
            doc.findAll(SearchQuery("不在书里")) { throw CancellationException() }
        }
    }

    @Test fun backThenForwardFollowsCurrentPageAndNewJumpBranches() {
        val first = Position(0, 5)
        val second = Position(1, 3)
        val history = JumpHistory().push(first)
        val (back, previous) = history.move(second, false)!!
        assertEquals(first, previous)
        assertEquals(second, back.move(first, true)!!.second)
        assertTrue(back.push(Position(0, 7)).forward.isEmpty())
        val many = (0..70).fold(JumpHistory()) { h, n -> h.push(Position(0, n)) }
        assertEquals(30, many.back.size)
        assertNull(JumpHistory().move(first, false))
    }

    @Test fun progressSliderNeverLeavesChapterOrSplitsASurrogatePair() {
        val long = Document(listOf(Chapter("上", "字".repeat(48_000)), Chapter("下","甲𠮷乙")))
        assertEquals(Position(0, 23999), long.withinChapter(0, .5f))
        assertEquals(Position(0, 47999), long.withinChapter(0, 2f))
        assertEquals(Position(1, 1), long.withinChapter(1, .7f))
        assertEquals(1f, long.totalProgress(Position(1, 1), true), 0f)
    }

    @Test fun categoryAppliesToTitleAndAuthorAndRecentSortIsStable() {
        val records = listOf(Book("a", "江河", "TXT", category = "游记", opened = 1),
            Book("b", "旅行", "EPUB", author = "江河", category = "小说", opened = 2),
            Book("c", "Jiang", "TXT", category = "游记", opened = 3))
        assertEquals(listOf("b"), filterShelf(records, "江河", "小说", ShelfOrder.Recent).map { it.id })
        assertEquals("c", filterShelf(records, " jiANG ", null, ShelfOrder.Recent).single().id)
        assertEquals(listOf("c", "b", "a"), filterShelf(records, "", null, ShelfOrder.Recent).map { it.id })
    }
}
