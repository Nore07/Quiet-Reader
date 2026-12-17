package com.nore07.quietreader

import android.net.TrafficStats
import android.os.Bundle
import android.os.Process
import androidx.compose.ui.test.*
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class DeviceAcceptanceTest : ReaderDriver() {
    @Test fun untrustedExternalResourcesStayOffline() {
        val uid = Process.myUid()
        val received = TrafficStats.getUidRxBytes(uid)
        val sent = TrafficStats.getUidTxBytes(uid)
        val html = """<h1>本地段落</h1><p>保留正文。</p><img src="https://example.invalid/no.png"/>
            <script src="https://example.invalid/no.js"></script>
            <p><a href="https://example.invalid/no">静态文字</a></p>"""
        openFixture("禁止外联.epub", EpubFixture.create(3, body = html))
        waitFor { page()?.text?.contains("保留正文") == true }
        ui.runOnIdle {
            val chapter = model.active!!.doc.chapters.first()
            assertTrue(chapter.links.isEmpty() && chapter.images.isEmpty())
        }
        val rx = TrafficStats.getUidRxBytes(uid)
        val tx = TrafficStats.getUidTxBytes(uid)
        val available = listOf(received, sent, rx, tx).all { it >= 0 }
        if (available) {
            assertEquals(received, rx)
            assertEquals(sent, tx)
        }
        InstrumentationRegistry.getInstrumentation().sendStatus(0, Bundle().apply {
            putString("stream", if (available) "\nQA traffic delta rx=0 tx=0\n" else "\nQA traffic stats unavailable\n")
        })
    }

    @Test fun eachPaperPreservesTheAnchorAndFinalProgress() {
        val body = "第一章 云影\n" + "长风正好，芦苇低垂，孤舟划过水面。\n".repeat(1200) + "第二章 落日\n潮退了。"
        openFixture("临江.txt", body.toByteArray())
        waitFor { page() != null }
        tapPage()
        ui.onNodeWithContentDescription("本章进度").performTouchInput { click(center) }
        waitFor { model.position.offset > 9_000 && page() != null }
        val at = ui.runOnIdle { model.position }
        assertEquals(0, at.chapter)
        click("排版")
        for (paper in listOf(Paper.White, Paper.Warm, Paper.Night, Paper.System)) {
            ui.onNodeWithText(paper.display).performScrollTo().performClick()
            waitFor { model.appearance.paper == paper && page() != null }
            ui.runOnIdle { assertEquals(at, model.position) }
        }
        ui.onNodeWithContentDescription("关闭面板").performClick()
        click("下一章")
        waitFor { model.position.chapter == 1 && page()?.text?.contains("潮退了") == true }
        ui.onNodeWithText("全书 100%").assertIsDisplayed()
        val id = ui.runOnIdle { model.active!!.book.id.also { model.closeBook() } }
        val db = (ui.activity.application as QuietApplication).database
        ui.waitUntil(5_000) { db.books().find(id)?.progress == 1f }
    }
}
