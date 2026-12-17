package com.nore07.quietreader

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.IntSize
import org.junit.Assert.*
import org.junit.Test

class PdfViewTest {
    @Test fun zoomAndTravelStayBounded() {
        val size = IntSize(900, 1600)
        val center = Offset(450f, 800f)
        val zoom = PdfView().transform(9f, Offset.Zero, center, size, 1f)
        assertEquals(5f, zoom.zoom, 0f)
        assertEquals(Offset.Zero, zoom.pan)
        val panned = zoom.transform(1f, Offset(9999f, -9999f), center, size, 1f)
        assertEquals(Offset(1800f, -1450f), panned.pan)
        assertEquals(PdfView(), panned.transform(.1f, Offset.Zero, center, size, 1f))
        assertEquals(PdfView(), PdfView().transform(Float.NaN, Offset.Zero, center, size, 1f))
    }
}
