package net.sigmabeta.sage.perfbench.device

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class StrokesTest {
    @Test
    fun oppositesPair() {
        StrokeDirection.entries.forEach { assertEquals(it, it.opposite.opposite) }
        assertEquals(StrokeDirection.UP, StrokeDirection.DOWN.opposite)
        assertEquals(StrokeDirection.LEFT, StrokeDirection.RIGHT.opposite)
    }

    @Test
    fun eachScrollerKindMovesItsContentTowardTheEnd() {
        assertEquals(StrokeDirection.DOWN, ScrollerKind.VERTICAL.towardEnd)
        assertEquals(StrokeDirection.RIGHT, ScrollerKind.HORIZONTAL.towardEnd)
    }

    @Test
    fun verticalCycleGoesOutShortAndBackLong() {
        assertEquals(
            listOf(Stroke(StrokeDirection.DOWN, 0.6f), Stroke(StrokeDirection.UP, 0.8f)),
            outAndBack(StrokeDirection.DOWN),
        )
    }

    @Test
    fun pagingTakesOneReturnStrokePerPage() {
        val plan = outAndBack(StrokeDirection.RIGHT, pages = 3, outPercent = 0.7f, returnPercent = 0.9f)
        val expected = List(3) { Stroke(StrokeDirection.RIGHT, 0.7f) } + List(3) { Stroke(StrokeDirection.LEFT, 0.9f) }
        assertEquals(expected, plan)
    }

    @Test
    fun rejectsNonsense() {
        assertFailsWith<IllegalArgumentException> { outAndBack(StrokeDirection.DOWN, pages = 0) }
        assertFailsWith<IllegalArgumentException> { outAndBack(StrokeDirection.DOWN, outPercent = 1.5f) }
    }
}
