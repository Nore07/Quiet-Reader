package com.nore07.quietreader

import org.junit.Assert.*
import org.junit.Test

class ImmersionTest {
    @Test fun thumbRegionsMirrorAndLeaveTheMiddleFree() {
        for (hand in Hand.entries) assertEquals(0, hand.direction(.5f, .8f))
        for (y in listOf(.05f, .39f, .40f, .55f, .94f)) {
            val expected = if (y < .4f) -1 else 1
            assertEquals(expected, Hand.Left.direction(.18f, y))
            assertEquals(expected, Hand.Right.direction(.82f, y))
            assertEquals(-1, Hand.Both.direction(.18f, y))
            assertEquals(1, Hand.Both.direction(.82f, y))
        }
    }

    @Test fun switchingPaperNeverReusesDayBrightnessAtNight() {
        val day = Immersion(day = 84, systemDay = false)
        assertEquals(.84f, day.brightness(false), .001f)
        assertEquals(-1f, day.brightness(true), .001f)
        assertEquals(.15f, day.copy(systemNight = false).brightness(true), .001f)
    }

    @Test fun reflowKeepsFoldOnlyOnThePageContainingTheBookmark() {
        val mark = Bookmark("demo", 3, 75, "", "", "")
        val marks = listOf(mark)
        assertNull(marks.onSheet(Position(3, 15), 75))
        assertNull(marks.onSheet(Position(4, 75)))
        assertSame(mark, marks.onSheet(Position(3, 75), 134))
        assertSame(mark, marks.onSheet(Position(3, 22), 82))
    }
}
