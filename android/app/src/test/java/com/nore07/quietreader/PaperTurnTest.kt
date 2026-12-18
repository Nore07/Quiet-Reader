package com.nore07.quietreader

import org.junit.Assert.*
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs

class PaperTurnTest {
    @Test fun curvedPaperHasAContinuousFrontAndBackAndReactsToTheTouchHeight() {
        val fold = PaperFold(1080f, 2100f, .45f, .85f, -90f)
        val arc = fold.radius * PI.toFloat()
        assertTrue(fold.radius in 20f..150f)
        assertTrue(fold.center in 450f..680f)
        assertEquals(-10f, fold.project(-10f), .001f)
        assertEquals(0f, fold.project(0f), .001f)
        assertEquals(fold.radius, fold.project(arc / 2), .001f)
        assertEquals(0f, fold.project(arc), .001f)
        assertEquals(-80f, fold.project(arc + 80), .001f)
        assertTrue(abs(fold.angle) > 1f)
        assertEquals(-fold.angle, PaperFold(1080f, 2100f, .45f, .15f, 90f).angle, .01f)
        assertEquals(0f, PaperFold(1080f, 2100f, 1f, .3f, 0f).radius, .001f)
    }

    @Test fun shortOrReversedDragsCancelButAQuickFlickWorks() {
        assertFalse(commitTurn(.02f, 15))
        assertFalse(commitTurn(.11f, 540))
        assertFalse(commitTurn(0f, 125))
        assertTrue(commitTurn(.16f, 115))
        assertTrue(commitTurn(.45f, 980))
    }
}
