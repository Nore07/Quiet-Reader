package com.nore07.quietreader

import androidx.compose.ui.test.*
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class BookcaseDeviceTest : ReaderDriver() {
    @Test fun multiShelfDayNightAndTakeBookByItsCover() {
        val store = ui.activity.application as QuietApplication
        ui.runOnIdle {
            model.closeBook()
            model.changeStyle(Appearance(paper = Paper.White))
        }
        val library = store.library
        val names = listOf("海上的春天", "城南的雨", "暮色里的花园", "河谷手记", "一座小站", "长风入松")
        val volumes = names.mapIndexed { i, title ->
            val bytes = ("第一章 " + title + "\n" + ("风吹起了信纸的一角，窗台上还留着昨日的露水。\n".repeat(100)))
                .toByteArray()
            val book = library.importBook("$title.txt", bytes.inputStream(),
                initialCategory = if (i < 3) "散文" else "旅行")
            library.save(book.book.id, book.doc, Position(0, (i + 1) * 145))
            book.book
        }
        val id = volumes.last().id
        ui.waitUntil(5000) { ui.onAllNodesWithTag("volume-" + id).fetchSemanticsNodes().isNotEmpty() }
        ui.capture("bookcase")
        ui.runOnIdle { model.changeStyle(Appearance(paper = Paper.Night)) }
        ui.capture("bookcase-night")
        ui.onNodeWithTag("bookcase").performScrollToNode(hasTestTag("volume-" + volumes[1].id))
        ui.mainClock.autoAdvance = false
        try {
            ui.onNodeWithTag("volume-" + volumes[1].id).assertIsDisplayed().performClick()
            ui.waitUntil(5000) { ui.runOnUiThread { model.active?.book?.id == volumes[1].id } }
            ui.mainClock.advanceTimeBy(170)
            ui.capture("take-book")
        } finally {
            ui.mainClock.autoAdvance = true
        }
        waitFor { model.active?.book?.id == volumes[1].id && page() != null }
        ui.runOnIdle {
            assertEquals(Position(0, 290), model.position)
            model.closeBook()
            model.changeStyle(Appearance())
        }
        ui.onNodeWithTag("bookcase").assertIsDisplayed()
    }
}
