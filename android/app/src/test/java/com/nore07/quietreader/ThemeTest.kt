package com.nore07.quietreader

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import org.junit.Assert.*
import org.junit.Test

class ThemeTest {
    private fun contrast(ink: Color, paper: Color) = (ink.luminance() + .05f) / (paper.luminance() + .05f)

    @Test fun nightUsesNeutralDarkGrayAndLegibleText() {
        val scheme = nightPalette
        for (surface in listOf(scheme.background, scheme.surface, scheme.surfaceVariant,
            scheme.surfaceContainer, scheme.surfaceContainerHigh, scheme.surfaceContainerHighest)) {
            assertEquals(surface.red, surface.green, 0f)
            assertEquals(surface.green, surface.blue, 0f)
            assertTrue(surface.red in .05f..0.19f)
        }
        assertTrue(scheme.background.red < .10f)
        assertTrue(scheme.background.red < scheme.surface.red)
        assertTrue(scheme.surface.red < scheme.surfaceVariant.red)
        assertTrue(contrast(scheme.onBackground, scheme.background) in 7f..10f)
        assertTrue(contrast(scheme.onSurfaceVariant, scheme.surfaceVariant) > 4.5f)
    }

    @Test fun nightUsesMutedBlueAccentsAndDarkControls() = with(nightPalette) {
        for (accent in listOf(primary, secondary, primaryContainer, secondaryContainer, inversePrimary)) {
            assertTrue("Expected blue instead of green: $accent", accent.blue > accent.green && accent.green > accent.red)
            assertTrue(accent.luminance() < .42f)
        }
        for (fill in listOf(primaryContainer, secondaryContainer, inverseSurface)) {
            assertTrue("Dark fill expected: $fill", fill.luminance() < .07f)
        }
        assertTrue(contrast(onPrimaryContainer, primaryContainer) > 4.5f)
        assertTrue(contrast(onSecondaryContainer, secondaryContainer) > 4.5f)
        assertTrue(contrast(inverseOnSurface, inverseSurface) > 4.5f)
        assertTrue(contrast(primary, primaryContainer) > 4.5f)
        assertTrue(contrast(primary, background) > 4.5f)
        assertTrue(contrast(onBackground, secondaryContainer) > 4.5f)
        assertEquals(secondaryContainer, actionFill)
        assertTrue(contrast(actionInk, actionFill) > 4.5f)
        assertTrue(trackFill.luminance() < .21f)
        assertTrue(contrast(trackFill, primaryContainer) >= 3f)
    }
}
