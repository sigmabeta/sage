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

    private fun startLabelShown(shown: Boolean, gap: Float, extended: Boolean = true): Boolean =
        levelBarStartLabelShown(shown, gap, hideBelow = 16f, showFrom = 24f, extended = extended)

    @Test
    fun `the start label hides below 16 and returns at 24`() {
        assertTrue(startLabelShown(shown = true, gap = 16f))
        assertFalse(startLabelShown(shown = true, gap = 15.9f))
        assertFalse(startLabelShown(shown = false, gap = 23.9f))
        assertTrue(startLabelShown(shown = false, gap = 24f))
    }

    @Test
    fun `between 16 and 24 the start label keeps its state`() {
        assertTrue(startLabelShown(shown = true, gap = 20f))
        assertFalse(startLabelShown(shown = false, gap = 20f))
    }

    @Test
    fun `a scale that is not extended always shows the start label`() {
        assertTrue(startLabelShown(shown = false, gap = 16f, extended = false))
    }

    @Test
    fun `the start label opacity is capped by the gap`() {
        fun opacity(fade: Float, gap: Float) = levelBarStartLabelOpacity(fade, gap, hideBelow = 16f)
        assertEquals(1f, opacity(fade = 1f, gap = 16f))
        assertEquals(1f, opacity(fade = 1f, gap = 300f))
        assertEquals(0.5f, opacity(fade = 1f, gap = 8f))
        assertEquals(0.25f, opacity(fade = 0.25f, gap = 8f))
        assertEquals(0f, opacity(fade = 1f, gap = -4f))
    }
}
