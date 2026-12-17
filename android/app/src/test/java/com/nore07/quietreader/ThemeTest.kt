package com.nore07.quietreader

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import org.junit.Assert.*
import org.junit.Test

class ThemeTest {
    @Test fun nightUsesNeutralDarkGrayAndLegibleText() {
        val scheme = nightPalette
        for (surface in listOf(scheme.background, scheme.surface, scheme.surfaceVariant,
            scheme.surfaceContainer, scheme.surfaceContainerHigh, scheme.primaryContainer)) {
            assertEquals(surface.red, surface.green, 0f)
            assertEquals(surface.green, surface.blue, 0f)
            assertTrue(surface.red in .08f..0.30f)
        }
        assertEquals(Color(0xff202020), scheme.background)
        assertTrue((scheme.onBackground.luminance() + .05f) / (scheme.background.luminance() + .05f) > 7f)
        assertTrue((scheme.onSurfaceVariant.luminance() + .05f) / (scheme.surfaceVariant.luminance() + .05f) > 4.5f)
    }
}
