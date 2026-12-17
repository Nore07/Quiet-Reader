package com.nore07.quietreader

import android.app.ActivityManager
import android.content.ComponentCallbacks2
import androidx.compose.ui.test.*
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class MemoryPressureTest : ReaderDriver() {
    @Suppress("DEPRECATION") // Android 8–13 still deliver running-low callbacks.
    @Test fun smallerCachesCanBeTrimmedAndAnotherPageDrawn() {
        val app = ui.activity.application as QuietApplication
        val lowRam = app.getSystemService(ActivityManager::class.java).isLowRamDevice
        try {
            app.configureCaches(true)
            assertEquals(8 * 1024 * 1024, PdfBook.cacheLimit)
            assertEquals(4 * 1024 * 1024, EpubImages.cacheLimit)
            openFixture("缓存测试.pdf", PdfFixture.make(6))
            ui.waitUntil(10_000) { ui.onAllNodesWithTag("pdfRendered").fetchSemanticsNodes().isNotEmpty() }
            assertTrue(PdfBook.cacheBytes in 1..PdfBook.cacheLimit)
            ui.runOnIdle { app.onTrimMemory(ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW) }
            assertEquals(0, PdfBook.cacheBytes)
            ui.runOnIdle { model.navigate(Position(5)) }
            ui.waitUntil(10_000) { ui.onAllNodesWithTag("pdfRendered").fetchSemanticsNodes().isNotEmpty() }
            assertTrue(PdfBook.cacheBytes in 1..PdfBook.cacheLimit)
            ui.runOnIdle {
                assertEquals(Position(5), model.position)
                app.onTrimMemory(ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN)
                assertEquals(0, PdfBook.cacheBytes)
                model.closeBook()
            }
        } finally {
            app.configureCaches(lowRam)
        }
    }
}
