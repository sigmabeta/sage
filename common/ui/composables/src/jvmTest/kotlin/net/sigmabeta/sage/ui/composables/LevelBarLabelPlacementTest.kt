package net.sigmabeta.sage.ui.composables

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class LevelBarLabelPlacementTest {
    private fun placement(
        endX: Float,
        startLabelWidth: Float = 60f,
        endLabelWidth: Float = 40f,
        barWidth: Float = 300f,
    ): LevelBarLabelPlacement = levelBarLabelPlacement(
        barWidth = barWidth,
        endX = endX,
        startLabelWidth = startLabelWidth,
        endLabelWidth = endLabelWidth,
        minGap = 16f,
    )

    @Test
    fun `scale not extended puts the end label at the bar far edge`() {
        val result = placement(endX = 300f)
        assertEquals(260f, result.endLabelStart)
        assertEquals(200f, result.gap)
        assertTrue(result.startLabelVisible)
    }

    @Test
    fun `extended with gap at least 16 centers the end label under the divider`() {
        val result = placement(endX = 150f)
        assertEquals(130f, result.endLabelStart)
        assertEquals(70f, result.gap)
        assertTrue(result.startLabelVisible)
    }

    @Test
    fun `divider near the far edge stops the end label at the bar edge`() {
        val result = placement(endX = 290f)
        assertEquals(260f, result.endLabelStart)
        assertEquals(200f, result.gap)
        assertTrue(result.startLabelVisible)
    }

    @Test
    fun `divider near the start keeps the end label centered and hides the start label`() {
        val result = placement(endX = 70f)
        assertEquals(50f, result.endLabelStart)
        assertEquals(-10f, result.gap)
        assertFalse(result.startLabelVisible)
    }

    @Test
    fun `end value almost at the start stops the end label at the bar start`() {
        val result = placement(endX = 5f)
        assertEquals(0f, result.endLabelStart)
        assertEquals(-60f, result.gap)
        assertFalse(result.startLabelVisible)
    }

    @Test
    fun `end position is the far edge when the scale is not extended`() {
        assertEquals(
            328f,
            levelBarEndX(barWidth = 328f, endFraction = 0.4, extended = false, minInset = 1f),
        )
    }

    @Test
    fun `end position rounds the end value on an extended bar`() {
        assertEquals(
            262f,
            levelBarEndX(barWidth = 328f, endFraction = 0.8, extended = true, minInset = 1f),
        )
    }

    @Test
    fun `end position clamps the divider one unit inside each edge`() {
        assertEquals(
            1f,
            levelBarEndX(barWidth = 328f, endFraction = 0.001, extended = true, minInset = 1f),
        )
        assertEquals(
            327f,
            levelBarEndX(barWidth = 328f, endFraction = 0.999, extended = true, minInset = 1f),
        )
    }

    @Test
    fun `a gap of exactly 16 keeps the start label and just under hides it`() {
        val exact = placement(endX = 96f)
        assertEquals(76f, exact.endLabelStart)
        assertEquals(16f, exact.gap)
        assertTrue(exact.startLabelVisible)

        val under = placement(endX = 95.875f)
        assertEquals(75.875f, under.endLabelStart)
        assertEquals(15.875f, under.gap)
        assertFalse(under.startLabelVisible)
    }
}
