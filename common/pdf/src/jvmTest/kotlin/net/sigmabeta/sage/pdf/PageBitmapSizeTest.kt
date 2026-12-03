package net.sigmabeta.sage.pdf

import kotlin.test.Test
import kotlin.test.assertEquals

class PageBitmapSizeTest {
    // US Letter is 612 x 792 pt.

    @Test
    fun squareBoundsFitTheTallPageByHeight() {
        val size = computePageBitmapSize(300, 300, 612, 792, zoom = 1f)

        assertEquals(232, size.width)
        assertEquals(300, size.height)
    }

    @Test
    fun tallBoundsFitThePageByWidth() {
        val size = computePageBitmapSize(400, 1000, 612, 792, zoom = 1f)

        assertEquals(400, size.width)
        assertEquals(518, size.height)
    }

    @Test
    fun zoomingPastBothBoundsClampsToTheBounds() {
        val size = computePageBitmapSize(400, 1000, 612, 792, zoom = 2f)

        assertEquals(400, size.width)
        assertEquals(1000, size.height)
    }

    @Test
    fun scalingFactorIsWhatThePageWasShrunkBy() {
        val size = computePageBitmapSize(400, 1000, 612, 792, zoom = 1f)

        assertEquals(0.6536f, size.scalingFactor, 0.0001f)
    }
}
