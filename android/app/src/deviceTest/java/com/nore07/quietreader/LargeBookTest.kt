package com.nore07.quietreader

import android.content.Context
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.SystemClock
import androidx.compose.ui.test.*
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.LargeTest
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

/** Run prepareText, then coldText in three fresh instrumentation processes. All data is synthetic. */
@LargeTest
@RunWith(AndroidJUnit4::class)
class LargeBookTest : ReaderDriver() {
    private val pref get() = ui.activity.getSharedPreferences("qa-perf", Context.MODE_PRIVATE)

    @Test fun prepareText() {
        val count = 5 * 1024 * 1024
        val bytes = ByteArray(count) { 32 }
        val line = ("路过渡口，看见船桅上栖着两只白色海鸟，远处山峦叠在一起，潮水慢慢地涨了上来。" +
            "陆行舟抬头望了一眼，掸了掸手上的水，把沾湿的信封放在栏杆旁边晾干。\n").toByteArray()
        val start = "第一章 远山\n".toByteArray()
        start.copyInto(bytes)
        var offset = start.size
        while (offset + line.size <= count) {
            line.copyInto(bytes, offset)
            offset += line.size
        }
        openFixture("五兆长文.txt", bytes)
        waitFor { page()?.text?.contains("远山") == true }
        val id = ui.runOnIdle { model.active!!.book.id }
        assertTrue(pref.edit().putString("large", id).commit())
        ui.runOnIdle { assertEquals(count.toLong(), model.active!!.source.length()); model.closeBook() }
    }

    private fun loadText() {
        if (!pref.contains("large")) prepareText()
        val id = pref.getString("large", null) ?: error("先运行 prepareText")
        ui.runOnIdle { model.open(id) }
        ui.waitUntil(40_000) { ui.runOnIdle { !model.working && page() != null } }
    }

    @Test fun coldText() {
        val separateProcess = pref.contains("large") &&
            InstrumentationRegistry.getArguments().getString("class")?.endsWith("LargeBookTest#coldText") == true
        val begun = SystemClock.elapsedRealtime()
        loadText()
        val visible = SystemClock.elapsedRealtime()
        val age = visible - android.os.Process.getStartElapsedRealtime()
        val prefix = if (separateProcess) "cold process to first page = $age ms, " else ""
        report(prefix + "book open = " + (visible - begun) + " ms")
        ui.runOnIdle { model.closeBook() }
    }

    @Test fun turnHundredPages() {
        loadText()
        ui.runOnIdle { model.jump(Position()) }
        waitFor { page() != null }
        val start = SystemClock.elapsedRealtime()
        repeat(100) {
            val before = ui.runOnIdle { model.position }
            ui.onNodeWithTag("readerPage").performTouchInput { click(centerRight.copy(x = width * .87f)) }
            waitFor { page() != null && model.position != before }
            ui.runOnIdle {
                assertTrue(model.position.offset > before.offset)
                assertEquals(0, model.position.chapter)
            }
        }
        val at = ui.runOnIdle { model.position.also { model.closeBook() } }
        loadText()
        ui.runOnIdle { assertEquals(at, model.position) }
        report("100 turns and reopen = " + (SystemClock.elapsedRealtime() - start) + " ms")
        ui.runOnIdle { model.jump(Position()); model.closeBook() }
    }

    @Test fun threeHundredScanPages() {
        openFixture("三百页扫描件.pdf", PdfFixture.make(300))
        ui.waitUntil(20_000) { ui.onAllNodesWithTag("pdfRendered").fetchSemanticsNodes().isNotEmpty() }
        ui.runOnIdle { assertEquals(300, model.active!!.doc.chapters.size) }
        for (index in listOf(1, 2, 99, 149, 208, 298, 299)) {
            ui.runOnIdle { model.navigate(Position(index)) }
            ui.waitUntil(15_000) { ui.onAllNodesWithTag("pdfRendered").fetchSemanticsNodes().isNotEmpty() }
            assertTrue(PdfBook.cacheBytes <= PdfBook.MAX_CACHE)
        }
        report("300-page scan cache = " + PdfBook.cacheBytes + " bytes")
        val id = ui.runOnIdle { model.active!!.book.id.also { model.closeBook() } }
        ui.runOnIdle { model.open(id) }
        waitFor { !model.working && model.position.chapter == 299 }
        ui.runOnIdle { model.closeBook() }
    }

    @Test fun processPermissionsExcludeNetworkAndSharedStorage() {
        val ctx = ui.activity
        listOf("INTERNET", "ACCESS_NETWORK_STATE", "READ_EXTERNAL_STORAGE", "WRITE_EXTERNAL_STORAGE",
            "MANAGE_EXTERNAL_STORAGE").forEach {
            assertEquals(PackageManager.PERMISSION_DENIED, ctx.checkSelfPermission("android.permission." + it))
        }
    }

    private fun report(label: String) {
        val runtime = Runtime.getRuntime()
        val used = (runtime.totalMemory() - runtime.freeMemory()) / (1024 * 1024)
        InstrumentationRegistry.getInstrumentation().sendStatus(0, Bundle().apply {
            putString("stream", "\n$label, used Java heap = $used MiB\n")
        })
    }
}
