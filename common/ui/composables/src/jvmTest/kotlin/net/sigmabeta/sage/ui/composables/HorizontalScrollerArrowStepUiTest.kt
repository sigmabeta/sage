package net.sigmabeta.sage.ui.composables

import androidx.compose.runtime.Composer
import androidx.compose.runtime.CompositionTracer
import androidx.compose.runtime.InternalComposeTracingApi
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.ScrollWheel
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import net.sigmabeta.sage.ui.composables.RowArrowsHost.Companion.CARD_WIDTH
import net.sigmabeta.sage.ui.composables.RowArrowsHost.Companion.CLEAR_END
import net.sigmabeta.sage.ui.composables.RowArrowsHost.Companion.CLEAR_START
import net.sigmabeta.sage.ui.composables.RowArrowsHost.Companion.NEXT_X
import net.sigmabeta.sage.ui.composables.RowArrowsHost.Companion.PREVIOUS_X
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Where a click on a row arrow leaves the cards of a 1040 dp row, and what can interrupt it. */
@OptIn(ExperimentalTestApi::class)
class HorizontalScrollerArrowStepUiTest {
    /** Cards start at 16, 264, 512, 760, 1008: card 3 ends at 1000, under the next button. */
    @Test
    fun `next brings the first cut-off card to the clear area's start`() = eachDirection { direction ->
        checkNext(direction, padding = 16.dp, targets = listOf(3, 6, 9))
    }

    /** Cards start at 0, 248, 496, 744, 992: card 3 ends exactly at the clear area's end. */
    @Test
    fun `next lands on the same place without a side margin`() = eachDirection { direction ->
        checkNext(direction, padding = 0.dp, targets = listOf(4, 7, 10))
    }

    @Test
    fun `previous brings the last cut-off card to the clear area's end`() = eachDirection { direction ->
        checkPrevious(direction, padding = 16.dp, nextClicks = 3, targets = listOf(8, 5))
    }

    @Test
    fun `previous lands on the same place without a side margin`() = eachDirection { direction ->
        checkPrevious(direction, padding = 0.dp, nextClicks = 3, targets = listOf(9, 6, 3))
    }

    /** Eight cards are 2008 dp long with their margins, so the row stops 968 dp along. */
    @Test
    fun `the row stops at its real ends`() = eachDirection { direction ->
        runComposeUiTest {
            val row = RowArrowsHost(this, count = 8, direction = direction)
            row.show()
            row.step(NEXT_X)
            row.step(NEXT_X)
            row.assertStart(7, 784f, "$direction: the last card keeps the side margin at the end")
            row.step(PREVIOUS_X)
            row.assertStart(4, CLEAR_END - CARD_WIDTH, "$direction: card 4 was cut off at the end")
            row.step(PREVIOUS_X)
            row.assertStart(0, 16f, "$direction: the first card keeps the side margin at the start")
        }
    }

    @Test
    fun `the row stops at its real ends without a side margin`() = eachDirection { direction ->
        runComposeUiTest {
            val row = RowArrowsHost(this, count = 8, padding = 0.dp, direction = direction)
            row.show()
            row.step(NEXT_X)
            row.step(NEXT_X)
            row.assertStart(7, 800f, "$direction: the last card ends at the row's edge")
            row.step(PREVIOUS_X)
            row.step(PREVIOUS_X)
            row.assertStart(0, 0f, "$direction: the first card starts at the row's edge")
        }
    }

    @Test
    fun `quick clicks are each measured from what is on screen`() = runComposeUiTest {
        val row = RowArrowsHost(this, count = 30)
        row.show()
        row.mouse { moveTo(row.at(NEXT_X)) }
        row.settle()
        mainClock.autoAdvance = false
        row.click(NEXT_X)
        var target = 3
        repeat(2) { click ->
            mainClock.advanceTimeBy(100)
            assertTrue(row.start(target) > CLEAR_START + 50f, "click $click comes while the row is moving")
            target = (0 until 30).first { card ->
                row.startOrNull(card)?.let { it + CARD_WIDTH > CLEAR_END } == true
            }
            row.click(NEXT_X)
        }
        mainClock.autoAdvance = true
        row.settle()
        assertTrue(target in 4..8, "three quick clicks go further than one and less than three slow ones: $target")
        row.assertStart(target, CLEAR_START, "the card cut off at the last click")
    }

    @Test
    fun `the wheel takes over a running step`() = runComposeUiTest {
        val row = RowArrowsHost(this, count = 12)
        val interruptedAt = row.startStep()
        row.mouse { scroll(-1f, ScrollWheel.Horizontal) }
        mainClock.autoAdvance = true
        row.settle()
        assertTrue(row.start(3) > interruptedAt, "card 3 went back from $interruptedAt: ${row.start(3)}")
    }

    @Test
    fun `a drag takes over a running step`() = runComposeUiTest {
        val row = RowArrowsHost(this, count = 12)
        val interruptedAt = row.startStep()
        // The test's input allows no touch while a mouse that has clicked is over the content.
        row.mouse { exit() }
        row.touch {
            down(row.at(400f))
            repeat(5) { moveBy(row.at(20f) - row.at(0f), delayMillis = 50) }
            up()
        }
        mainClock.autoAdvance = true
        row.settle()
        assertTrue(row.start(3) > interruptedAt, "card 3 went back from $interruptedAt: ${row.start(3)}")
    }

    /** Clicks next and stops the clock while the row is moving. Returns where card 3 is then. */
    private fun RowArrowsHost.startStep(): Float {
        show()
        mouse { moveTo(at(NEXT_X)) }
        settle()
        clock.autoAdvance = false
        click(NEXT_X)
        clock.advanceTimeBy(100)
        val start = start(3)
        assertTrue(start in CLEAR_START + 50f..700f, "card 3 is part-way from 760 to 56: $start")
        return start
    }

    @Test
    fun `at an animation scale of zero the arrows and the row settle within a few frames`() = runComposeUiTest {
        val row = RowArrowsHost(this, count = 12, animationScale = 0f)
        row.show()
        mainClock.autoAdvance = false
        fun frames(count: Int) = repeat(count) { mainClock.advanceTimeByFrame() }
        row.mouse { moveTo(row.at(NEXT_X)) }
        frames(3)
        assertEquals(1, row.arrowCount(), "next is shown")
        row.click(NEXT_X)
        frames(3)
        row.assertStart(3, CLEAR_START, "the step is done")
        assertEquals(2, row.arrowCount(), "previous is shown")
        row.mouse { moveTo(row.at(500f, 150f)) }
        frames(5)
        assertEquals(0, row.arrowCount(), "both are gone")
    }

    @Test
    fun `a row at rest composes no buttons`() = runComposeUiTest {
        val row = RowArrowsHost(this, count = 12)
        row.show()
        assertEquals(0, row.arrowCount(), "before the mouse arrives")
        row.step(NEXT_X)
        assertEquals(2, row.arrowCount(), "the unmerged tree has both buttons in the middle")
        row.mouse { moveTo(row.at(500f, 150f)) }
        row.settle()
        assertEquals(0, row.arrowCount(), "after the mouse left")
    }

    @OptIn(InternalComposeTracingApi::class)
    @Test
    fun `scrolling does not recompose the row or its buttons`() = runComposeUiTest {
        val compositions = mutableListOf<String>()
        Composer.setTracer(
            object : CompositionTracer {
                override fun traceEventStart(key: Int, dirty1: Int, dirty2: Int, info: String) {
                    val name = info.substringBefore(" (").substringAfterLast('.')
                    if (name == "HorizontalScroller" || name == "RowArrowButton") compositions += name
                }

                override fun traceEventEnd() = Unit
                override fun isTraceInProgress() = true
            },
        )
        try {
            val row = RowArrowsHost(this, count = 12)
            row.show()
            row.step(NEXT_X)
            row.hoverRow()
            assertEquals(setOf("HorizontalScroller", "RowArrowButton"), compositions.toSet(), "what is traced")
            compositions.clear()
            mainClock.autoAdvance = false
            onNode(hasScrollAction()).performSemanticsAction(SemanticsActions.ScrollBy) {
                assertTrue(it(-40f, 0f), "the row accepted the scroll")
            }
            val positions = (1..30).map {
                mainClock.advanceTimeByFrame()
                row.start(3)
            }
            assertTrue(positions.distinct().size > 5, "the row moved over several frames: $positions")
            assertEquals(emptyList(), compositions, "compositions while the row scrolled")
        } finally {
            Composer.setTracer(null)
        }
    }

    private fun checkNext(direction: LayoutDirection, padding: Dp, targets: List<Int>) = runComposeUiTest {
        val row = RowArrowsHost(this, count = 20, padding = padding, direction = direction)
        row.show()
        targets.forEach { card ->
            row.step(NEXT_X)
            row.assertStart(card, CLEAR_START, "$direction, $padding: card $card after a click on next")
        }
    }

    private fun checkPrevious(
        direction: LayoutDirection,
        padding: Dp,
        nextClicks: Int,
        targets: List<Int>,
    ) = runComposeUiTest {
        val row = RowArrowsHost(this, count = 20, padding = padding, direction = direction)
        row.show()
        repeat(nextClicks) { row.step(NEXT_X) }
        targets.forEach { card ->
            row.step(PREVIOUS_X)
            row.assertStart(
                card,
                CLEAR_END - CARD_WIDTH,
                "$direction, $padding: card $card after a click on previous",
            )
        }
    }

    private fun eachDirection(check: (LayoutDirection) -> Unit) = LayoutDirection.entries.forEach(check)
}
