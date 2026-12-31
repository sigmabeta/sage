package net.sigmabeta.sage.ui.imageviewer

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ImageBandTest {
    @Test
    fun `an image up to one band high is a single band`() {
        assertEquals(listOf(ImageBand(0, 914)), bandsOf(914))
        assertEquals(listOf(ImageBand(0, 2048)), bandsOf(2048))
    }

    @Test
    fun `a higher image is cut into full bands and a rest`() {
        assertEquals(listOf(ImageBand(0, 2048), ImageBand(2048, 1)), bandsOf(2049))
        assertEquals(
            listOf(ImageBand(0, 2048), ImageBand(2048, 2048), ImageBand(4096, 904)),
            bandsOf(5000),
        )
    }

    @Test
    fun `at Real size each band is drawn pixel for pixel`() {
        val (first, second) = bandsOf(3000)
        assertEquals(-100 until 1948, first.placeIn(imageHeight = 3000, drawnTop = -100, drawnHeight = 3000))
        assertEquals(1948 until 2900, second.placeIn(imageHeight = 3000, drawnTop = -100, drawnHeight = 3000))
    }

    @Test
    fun `scaled bands meet on the same whole pixel and fill the image`() {
        val rows = bandsOf(5000).map { it.placeIn(imageHeight = 5000, drawnTop = 7, drawnHeight = 1777) }
        assertEquals(7, rows.first().first)
        assertEquals(7 + 1777 - 1, rows.last().last)
        rows.zipWithNext().forEach { (above, below) -> assertEquals(above.last + 1, below.first) }
    }

    @Test
    fun `a band off the display isn't drawn`() {
        assertTrue(isOnDisplay(-10..0, displayHeight = 800))
        assertFalse(isOnDisplay(-10..-1, displayHeight = 800))
        assertTrue(isOnDisplay(799..2000, displayHeight = 800))
        assertFalse(isOnDisplay(800..2000, displayHeight = 800))
    }
}
