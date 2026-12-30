package net.sigmabeta.sage.ui.composables

import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * The pure step rule behind the row arrows: a 1040 unit wide row has a clear area from 56 to 984
 * (8 inset, 40 button and 8 gap at each end). Cards are laid out along the row in logical order.
 */
class RowArrowDistanceTest {
    private val rowWidth = 1040f
    private val clearInset = 56f
    private val gap = 8f

    private fun uniform(width: Float, count: Int, sideMargin: Float, scroll: Float = 0f): List<RowArrowCard> =
        List(count) { index ->
            val start = sideMargin + index * (width + gap) - scroll
            RowArrowCard(start, start + width)
        }

    private fun distance(
        direction: RowArrowDirection,
        cards: List<RowArrowCard>,
        width: Float = rowWidth,
        inset: Float = clearInset,
    ): Float = rowArrowDistance(direction, width, inset, cards)

    @Test
    fun `next moves the first status card past the far edge to the clear start`() {
        val cards = uniform(240f, 8, sideMargin = 16f)
        // Card 3 runs from 760 to 1000, past the clear far end at 984.
        assertEquals(704f, distance(RowArrowDirection.Next, cards))
    }

    @Test
    fun `next moves five 160 tiles at once`() {
        val cards = uniform(160f, 12, sideMargin = 16f)
        // Tile 5 runs from 856 to 1016, past the clear far end at 984.
        assertEquals(800f, distance(RowArrowDirection.Next, cards))
    }

    @Test
    fun `previous moves the last card starting before the clear start so its far edge meets the clear far end`() {
        // Status cards scrolled by 1400: card 5 runs from -144 to 96, the last starting before 56.
        val cards = uniform(240f, 12, sideMargin = 16f, scroll = 1400f)
        assertEquals(-888f, distance(RowArrowDirection.Previous, cards))
    }

    @Test
    fun `next and previous move in opposite directions in the same row position`() {
        val cards = uniform(240f, 12, sideMargin = 16f, scroll = 1400f)
        assertEquals(792f, distance(RowArrowDirection.Next, cards))
        assertEquals(-888f, distance(RowArrowDirection.Previous, cards))
    }

    @Test
    fun `mixed card widths use the card at the clear edges`() {
        val cards = listOf(
            RowArrowCard(16f, 116f),
            RowArrowCard(124f, 424f),
            RowArrowCard(432f, 652f),
            RowArrowCard(660f, 900f),
            RowArrowCard(908f, 1108f),
            RowArrowCard(1116f, 1316f),
        )
        // Card 4 is the first ending past 984: moving its start 908 to 56.
        assertEquals(852f, distance(RowArrowDirection.Next, cards))

        val scrolled = listOf(
            RowArrowCard(-300f, -100f),
            RowArrowCard(-92f, 208f),
            RowArrowCard(216f, 516f),
            RowArrowCard(524f, 724f),
            RowArrowCard(732f, 972f),
            RowArrowCard(980f, 1180f),
        )
        // Card 1 is the last starting before 56: moving its end 208 to 984.
        assertEquals(-776f, distance(RowArrowDirection.Previous, scrolled))
    }

    @Test
    fun `a card covering the clear area falls back to its neighbour in that direction`() {
        val wideThenNext = listOf(
            RowArrowCard(16f, 1016f),
            RowArrowCard(1024f, 1264f),
        )
        assertEquals(968f, distance(RowArrowDirection.Next, wideThenNext))

        val previousThenWide = listOf(
            RowArrowCard(-1000f, -16f),
            RowArrowCard(16f, 1016f),
        )
        assertEquals(-1000f, distance(RowArrowDirection.Previous, previousThenWide))
    }

    @Test
    fun `a card about as wide as the clear area falls back when no neighbour is laid out`() {
        val wide = listOf(RowArrowCard(54f, 986f))
        // Clear width is 928; the wide card spans the whole clear area both ways.
        assertEquals(928f, distance(RowArrowDirection.Next, wide))
        assertEquals(-928f, distance(RowArrowDirection.Previous, wide))
    }

    @Test
    fun `a wider card with no laid-out neighbour falls back to the clear width`() {
        val wide = listOf(RowArrowCard(16f, 1016f))
        assertEquals(928f, distance(RowArrowDirection.Next, wide))
        assertEquals(-928f, distance(RowArrowDirection.Previous, wide))
    }

    @Test
    fun `a narrow row whose clear area is narrower than half the row falls back to half the row width`() {
        val wide = listOf(RowArrowCard(10f, 190f))
        // Row 200: clear area 56..144 is 88 wide, narrower than half the row (100).
        assertEquals(100f, distance(RowArrowDirection.Next, wide, width = 200f))
        assertEquals(-100f, distance(RowArrowDirection.Previous, wide, width = 200f))
    }

    @Test
    fun `a side margin of zero still measures from the row edge`() {
        val cards = uniform(160f, 12, sideMargin = 0f)
        // Tile 5 runs from 840 to 1000; moving its start to 56.
        assertEquals(784f, distance(RowArrowDirection.Next, cards))

        val scrolled = uniform(160f, 12, sideMargin = 0f, scroll = 1000f)
        // Last tile starting before 56 starts at 8 and ends at 168.
        assertEquals(-816f, distance(RowArrowDirection.Previous, scrolled))
    }

    @Test
    fun `an empty row moves by the fallback step in the requested direction`() {
        assertEquals(928f, distance(RowArrowDirection.Next, emptyList()))
        assertEquals(-928f, distance(RowArrowDirection.Previous, emptyList()))
    }
}
