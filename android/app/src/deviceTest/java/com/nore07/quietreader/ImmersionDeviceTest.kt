package com.nore07.quietreader

import android.graphics.Bitmap
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import androidx.compose.ui.test.*
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ImmersionDeviceTest : ReaderDriver() {
    @Test fun bookOverridesSurviveReopeningWithDifferentDefaults() {
        val phase = InstrumentationRegistry.getArguments().getString("phase")
        val app = ui.activity.application as QuietApplication
        val saved = app.getSharedPreferences("qa-immersion", 0)
        val style = Appearance(Paper.White, 24, BookFont.Serif, 170, 4, 8, 26)
        if (phase != "resume") {
            openFixture("晨间.txt", ("清晨的风，吹过寂静的小镇。\n".repeat(100)).toByteArray())
            val id = ui.runOnIdle {
                model.setIndividual(true)
                model.changeStyle(style)
                model.chooseReadingMode(ReadingMode.Scroll)
                model.jump(Position(0, 94))
                model.foldCorner(model.position)
                model.active!!.book.id
            }
            ui.waitUntil(5000) { app.database.notes().list(id).any { it.offset == 94 } }
            ui.runOnIdle {
                model.closeBook()
                model.changeStyle(Appearance(Paper.Night, 17))
            }
            ui.waitUntil(5000) { app.database.books().find(id)?.offset == 94 && app.database.styles().get()?.appearance()?.size == 17 }
            check(saved.edit().putString("id", id).putLong("process", android.os.Process.getStartElapsedRealtime()).commit())
            if (phase == "save") return
        } else {
            assertNotEquals(saved.getLong("process", -1L), android.os.Process.getStartElapsedRealtime())
        }
        ui.runOnIdle { model.open(requireNotNull(saved.getString("id", null))) }
        waitFor { model.active != null && page() != null }
        ui.waitUntil(5000) { ui.onAllNodesWithContentDescription("编辑折角书签").fetchSemanticsNodes().isNotEmpty() }
        ui.runOnIdle {
            assertEquals(style.copy(paper = Paper.Night), model.appearance)
            assertEquals(ReadingMode.Scroll, model.readingMode)
            assertEquals(Position(0, 94), model.position)
            model.setIndividual(false)
            assertEquals(17, model.appearance.size)
            assertEquals(ReadingMode.Curl, model.readingMode)
            model.closeBook()
            model.changeStyle(Appearance())
        }
    }

    @Test fun nightOptionsShowCurrentBrightnessAndPersist() {
        openFixture("夜读.txt", "第一章 月下\n云收月出，江面映着远山。".toByteArray())
        try {
            ui.runOnIdle {
                model.changeStyle(Appearance(Paper.Night))
                model.configure(Immersion(hand = Hand.Right, feedback = true, systemNight = false, night = 22))
            }
            waitFor { page() != null }
            tapPage()
            click("沉浸")
            ui.onNodeWithText("22%").assertIsDisplayed()
            ui.runOnIdle {
                assertEquals(.22f, ui.activity.window.attributes.screenBrightness, .001f)
                assertEquals(model.immersion, Immersion.read(ui.activity.getSharedPreferences("appearance", 0)))
            }
            if (InstrumentationRegistry.getArguments().getString("evidence") == "true") {
                val bitmap = ui.onNode(isDialog()).captureToImage().asAndroidBitmap()
                File(ui.activity.cacheDir, "immersion-night.png").outputStream().use {
                    bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)
                }
            }
        } finally {
            ui.runOnIdle {
                model.configure(Immersion())
                model.changeStyle(Appearance())
            }
        }
    }

    @Test fun pdfUsesItsOwnModeAndRightHandZones() {
        openFixture("山川.pdf", PdfFixture.make())
        try {
            ui.runOnIdle {
                model.setIndividual(true)
                model.configure(Immersion(hand = Hand.Right))
                model.chooseReadingMode(ReadingMode.Scroll)
            }
            ui.waitUntil(10000) { ui.onAllNodesWithTag("pdf-sheet-0").fetchSemanticsNodes().isNotEmpty() }
            val body = ui.onNodeWithTag("pdfPage")
            body.performTouchInput { click(Offset(width * .85f, height * .8f)) }
            waitFor { model.position == Position(1) }
            body.performTouchInput { click(Offset(width * .85f, height * .2f)) }
            waitFor { model.position == Position() }
            ui.runOnIdle { model.chooseReadingMode(ReadingMode.Curl) }
            ui.waitUntil(10000) { ui.onAllNodesWithTag("pdfRendered").fetchSemanticsNodes().isNotEmpty() }
            body.performTouchInput { click(Offset(width * .85f, height * .8f)) }
            waitFor { model.position == Position(1) }
            body.performTouchInput { click(Offset(width * .85f, height * .2f)) }
            waitFor { model.position == Position() }
        } finally {
            ui.runOnIdle {
                model.setIndividual(false)
                model.configure(Immersion())
            }
        }
    }

    @Test fun scrollTapZonesUseScreenHeightAcrossLongEpubBlocks() {
        val body = "<h1>第一章 湖面</h1>" + "<p>岸边的小舟随波起伏，帆影渐渐消失在雾中。</p>".repeat(140)
        openFixture("湖面.epub", EpubFixture.create(3, body = body))
        try {
            ui.runOnIdle {
                model.configure(Immersion(hand = Hand.Right))
                model.chooseReadingMode(ReadingMode.Scroll)
            }
            waitFor { page() != null }
            val page = ui.onNodeWithTag("readerPage")
            page.performTouchInput { click(Offset(width * .85f, height * .8f)) }
            waitFor { model.position.offset > 0 }
            ui.waitForIdle()
            val offset = ui.runOnIdle { model.position.offset }
            page.performTouchInput { click(Offset(width * .85f, height * .22f)) }
            waitFor { model.position.offset < offset }
        } finally {
            ui.runOnIdle {
                model.configure(Immersion())
                model.chooseReadingMode(ReadingMode.Curl)
            }
        }
    }
}
