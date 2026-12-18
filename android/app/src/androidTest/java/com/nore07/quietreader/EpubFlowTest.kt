package com.nore07.quietreader

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import androidx.compose.ui.test.*
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.ByteArrayOutputStream

@RunWith(AndroidJUnit4::class)
class EpubFlowTest : ReaderDriver() {
    private fun picture(): ByteArray {
        val bitmap = Bitmap.createBitmap(360, 168, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.drawColor(Color.rgb(70, 110, 138))
        canvas.drawCircle(264f, 65f, 31f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(251, 218, 171) })
        canvas.drawRect(0f, 102f, 360f, 168f, Paint().apply { color = Color.rgb(34, 60, 82) })
        return ByteArrayOutputStream().use {
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)
            bitmap.recycle()
            it.toByteArray()
        }
    }

    @Test fun scrollingIllustratedTextFollowsALinkAndReturnsToOriginalReadingPosition() {
        val html = """<h1>第一章 夜航</h1><p id="second">小舟靠岸，<a href="note.xhtml#n1">注一</a>。</p>
            <p><img src="../images/light.png" alt="远处的灯"/></p>""" + "<p>河岸的灯一盏一盏地亮起来。</p>".repeat(60)
        openFixture("夜航.epub", EpubFixture.create(3, body = html, picture = picture()))
        ui.runOnIdle { model.chooseReadingMode(ReadingMode.Scroll) }
        try {
            waitFor { page()?.text?.contains("注一") == true && page()?.text?.hasImages() == true }
            ui.capture("scroll-epub")
            tapWord("注一")
            waitFor { model.position.chapter == 1 && !model.menu }
            ui.onNodeWithTag("scroll-block-1-0").assertIsDisplayed()
            ui.runOnIdle { model.stepHistory(false) }
            waitFor { model.position == Position() && page()?.text?.contains("注一") == true }
            ui.onNodeWithTag("readerPage").performTouchInput { swipeUp() }
            waitFor { model.position != Position() }
        } finally { ui.runOnIdle { model.chooseReadingMode(ReadingMode.Curl) } }
    }

    @Test fun nestedTocFootnoteAndSecondQuoteSurviveReflow() {
        for (v in 2..3) {
            openFixture("sample.epub", EpubFixture.create(v, picture = picture()))
            waitFor { page()?.text?.contains("夜航") == true }
            tapPage()
            click("目录")
            click("水边的灯")
            waitFor { page()?.text?.contains("水边的灯") == true && !model.menu }
            val second = ui.runOnIdle {
                val doc = model.active!!.doc
                Position(0, doc.chapters[0].text.lastIndexOf(EpubFixture.sentence))
            }
            ui.runOnIdle { model.jump(second) }
            waitFor { page()?.text?.contains(EpubFixture.sentence) == true }
            val id = ui.runOnIdle {
                val id = model.active!!.book.id
                model.changeStyle(Appearance(font = BookFont.Serif, size = 22, paper = Paper.Warm))
                model.closeBook()
                id
            }
            ui.runOnIdle { model.open(id) }
            waitFor { page()?.text?.contains(EpubFixture.sentence) == true }
            ui.runOnIdle {
                assertEquals(second, model.position)
                val chapter = model.active!!.doc.chapters.first()
                model.jump(Position(0, chapter.links.first().start))
            }
            waitFor { page()?.text?.contains("注一") == true }
            ui.capture("epub$v")
            tapWord("注一")
            waitFor { model.position.chapter == 1 && page()?.text?.contains("回到原文") == true }
            tapWord("回到原文")
            waitFor { model.position == second && page()?.text?.contains(EpubFixture.sentence) == true }
            ui.runOnIdle { model.closeBook() }
        }
    }
}
