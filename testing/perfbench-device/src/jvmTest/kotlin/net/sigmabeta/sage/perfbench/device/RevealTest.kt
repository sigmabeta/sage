package net.sigmabeta.sage.perfbench.device

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class RevealTest {
    // A 600x1024 tablet's Home feed under an expanded top bar, and its image row.
    private val feed = Bounds(80, 88, 600, 1024)
    private val rowHeight = 213

    @Test
    fun placementTableNamesEveryCase() {
        val cases = listOf(
            RevealView(feed, Bounds(80, 697, 600, 910)) to Placement.WHOLE,
            RevealView(feed, Bounds(80, 900, 600, 1024)) to Placement.AFTER,
            RevealView(feed, Bounds(80, 1100, 600, 1313)) to Placement.AFTER,
            RevealView(feed, Bounds(80, 88, 600, 200)) to Placement.BEFORE,
            RevealView(feed, null) to Placement.ABSENT,
            RevealView(null, Bounds(80, 697, 600, 910)) to Placement.WHOLE,
            RevealView(null, null) to Placement.ABSENT,
        )
        cases.forEach { (view, expected) -> assertEquals(expected, placementOf(view, ScrollerKind.VERTICAL), "$view") }
        val cutAtTheRight = RevealView(feed, Bounds(500, 300, 600, 400))
        assertEquals(Placement.AFTER, placementOf(cutAtTheRight, ScrollerKind.HORIZONTAL))
    }

    @Test
    fun alreadyVisibleTargetIsNotStroked() {
        val driver = FakeDriver(rowTop = 697)
        val reveal = reveal(driver, ScrollerKind.VERTICAL, "Home's image row")
        assertFalse(reveal.moved)
        assertEquals(emptyList(), driver.strokes)
        assertTrue(driver.logs.single().contains("already in view, no stroke"))
    }

    @Test
    fun targetBelowTheFoldIsStrokedUntilWhole() {
        val driver = FakeDriver(rowTop = 1300, pxPerStroke = 300)
        val reveal = reveal(driver, ScrollerKind.VERTICAL, "Home's image row")
        assertEquals(2, reveal.strokes)
        assertEquals(List(2) { Stroke(StrokeDirection.DOWN, DEFAULT_OUT_PERCENT) }, driver.strokes)
        assertEquals(Placement.WHOLE, placementOf(driver.look(), ScrollerKind.VERTICAL))
    }

    @Test
    fun targetNotYetComposedIsStrokedUntilWhole() {
        val driver = FakeDriver(rowTop = 1500, pxPerStroke = 400, composedBelow = 1200)
        assertEquals(Placement.ABSENT, placementOf(driver.look(), ScrollerKind.VERTICAL))
        assertEquals(2, reveal(driver, ScrollerKind.VERTICAL, "Home's image row").strokes)
    }

    @Test
    fun undoAfterNoMoveDoesNotStroke() {
        val driver = FakeDriver(rowTop = 697)
        val reveal = reveal(driver, ScrollerKind.VERTICAL, "Home's image row")
        assertEquals(UndoOutcome.NOTHING_TO_UNDO, reveal.undo())
        assertEquals(emptyList(), driver.strokes)
        assertEquals(0, driver.returnChecks)
    }

    @Test
    fun undoStrokesBackOncePerStrokeAndChecksTheReturn() {
        val driver = FakeDriver(rowTop = 1300, pxPerStroke = 300)
        val reveal = reveal(driver, ScrollerKind.VERTICAL, "Home's image row")
        assertEquals(UndoOutcome.RETURNED, reveal.undo())
        assertEquals(List(2) { Stroke(StrokeDirection.UP, DEFAULT_RETURN_PERCENT) }, driver.strokes.drop(2))
        assertEquals(1, driver.returnChecks)
        assertEquals(UndoOutcome.NOTHING_TO_UNDO, reveal.undo())
    }

    @Test
    fun undoWhenTheScrollerIsGoneAfterAMoveLogsInsteadOfThrowing() {
        // The stroke collapses the top bar: the viewport grows, the content fits and the feed stops scrolling.
        val driver = FakeDriver(rowTop = 950, pxPerStroke = 300, scrollerAfterStrokes = 1)
        val reveal = reveal(driver, ScrollerKind.VERTICAL, "Home's image row")
        assertTrue(reveal.moved)
        assertEquals(UndoOutcome.SCROLLER_GONE, reveal.undo())
        assertEquals(1, driver.strokes.size)
        assertEquals(0, driver.returnChecks)
        assertTrue(driver.logs.last().contains("no scroller to return with after 0 of 1 return strokes"))
    }

    @Test
    fun aTargetBeforeTheStartFails() {
        val driver = FakeDriver(rowTop = 0)
        val failure = assertFailsWith<IllegalStateException> { reveal(driver, ScrollerKind.VERTICAL, "the row") }
        assertTrue("before the start" in failure.message.orEmpty())
        assertEquals(emptyList(), driver.strokes)
    }

    @Test
    fun aTargetThatNeverArrivesFailsAfterTheStrokeLimit() {
        val driver = FakeDriver(rowTop = 10_000, pxPerStroke = 100)
        val failure = assertFailsWith<IllegalStateException> {
            reveal(driver, ScrollerKind.VERTICAL, "the row", maxStrokes = 3)
        }
        assertTrue("after 3 strokes" in failure.message.orEmpty())
        assertEquals(3, driver.strokes.size)
    }

    @Test
    fun anOffscreenTargetWithNoScrollerFails() {
        val driver = FakeDriver(rowTop = 1500, scrollerAfterStrokes = 0, composedBelow = 1200)
        val failure = assertFailsWith<IllegalStateException> { reveal(driver, ScrollerKind.VERTICAL, "the row") }
        assertTrue("no scroller" in failure.message.orEmpty())
    }

    /**
     * A vertical feed whose image row starts [rowTop] px down the screen. Each stroke down moves the
     * content [pxPerStroke]; the feed is scrollable only for its first [scrollerAfterStrokes] strokes
     * down, and a row whose top is at or below [composedBelow] is not composed yet.
     */
    private inner class FakeDriver(
        private var rowTop: Int,
        private val pxPerStroke: Int = 300,
        private val scrollerAfterStrokes: Int = Int.MAX_VALUE,
        private val composedBelow: Int = Int.MAX_VALUE,
    ) : RevealDriver {
        val strokes = mutableListOf<Stroke>()
        val logs = mutableListOf<String>()
        var returnChecks = 0
        private var down = 0

        override fun look(): RevealView = RevealView(
            viewport = feed.takeIf { hasScroller() },
            target = Bounds(feed.left, rowTop, feed.right, rowTop + rowHeight).takeIf { rowTop < composedBelow },
        )

        override fun hasScroller(): Boolean = down < scrollerAfterStrokes

        override fun stroke(stroke: Stroke) {
            check(hasScroller()) { "No vertical scrollable container" }
            strokes += stroke
            if (stroke.direction == StrokeDirection.DOWN) {
                down++
                rowTop -= pxPerStroke
            } else {
                down--
                rowTop += pxPerStroke
            }
        }

        override fun settledPosition(): Position = listOf("row@0,$rowTop")

        override fun checkReturned(start: Position) {
            returnChecks++
            checkReturned("the feed", start, settledPosition(), "after the reveal's return")
        }

        override fun log(message: String) {
            logs += message
        }
    }
}
