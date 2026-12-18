package com.nore07.quietreader

import org.junit.Assert.*
import org.junit.Test

class BookcaseTest {
    private val books = listOf("散文", "诗", "散文", "", "诗", "散文", "散文").mapIndexed { n, category ->
        Book("0$n", "短篇$n", "TXT", category = category, added = n.toLong())
    }

    @Test fun shelvesRespectSelectedSortWithoutMixingCategoriesOrFillingEmptySlots() {
        val rows = shelfRows(filterShelf(books, "", null, ShelfOrder.Title), 3)
        assertEquals(listOf(listOf("00","02","05"), listOf("06"), listOf("01","04"), listOf("03")),
            rows.map { row -> row.books.map { it.id } })
        assertEquals(listOf(4, 0, 2, 1), rows.map { it.sectionSize })
        assertEquals(listOf("散文", "散文", "诗", ""), rows.map { it.category })
        assertEquals(listOf("06","05","02","00"), shelfRows(filterShelf(books, "", "散文", ShelfOrder.Added), 2)
            .flatMap { it.books }.map { it.id })
        assertEquals(books.size, shelfRows(books, 1).size)
        assertTrue(shelfRows(emptyList(), 2).isEmpty())
    }
}
