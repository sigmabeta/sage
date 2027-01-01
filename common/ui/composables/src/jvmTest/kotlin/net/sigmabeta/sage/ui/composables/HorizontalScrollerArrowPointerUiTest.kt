package net.sigmabeta.sage.ui.composables

import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.MouseButton
import androidx.compose.ui.test.ScrollWheel
import androidx.compose.ui.test.v2.runComposeUiTest
import net.sigmabeta.sage.ui.composables.RowArrowsHost.Companion.CLEAR_START
import net.sigmabeta.sage.ui.composables.RowArrowsHost.Companion.MIDDLE_Y
import net.sigmabeta.sage.ui.composables.RowArrowsHost.Companion.NEXT_X
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Which pointer input the row arrows take and which they leave to the row. At rest the next button's
 * centre is over card 4.
 */
@OptIn(ExperimentalTestApi::class)
class HorizontalScrollerArrowPointerUiTest {
    private fun ComposeUiTest.shownRow(count: Int = 12): RowArrowsHost {
        val row = RowArrowsHost(this, count)
        row.show()
        row.hoverRow()
        assertEquals(1, row.arrowCount(), "next is shown at the start")
        return row
    }

    /** Opening card 4 focuses it, which scrolls it into view. A step would bring card 3 from 760 to 56. */
    private fun RowArrowsHost.assertOnlyFocusScrolled() {
        assertTrue(start(3) > 500f, "the row did not step: ${start(3)}")
    }

    @Test
    fun `a drag that ends off the row leaves no arrows`() = runComposeUiTest {
        val row = shownRow()
        row.mouse {
            press()
            moveTo(row.at(500f, 120f))
            moveTo(row.at(500f, 160f))
        }
        row.settle()
        assertEquals(0, row.arrowCount(), "while the button is held off the row")
        row.mouse { release() }
        row.settle()
        assertEquals(0, row.arrowCount(), "after the release off the row")
    }

    @Test
    fun `a drag that comes from outside and leaves again leaves no arrows`() = runComposeUiTest {
        val row = shownRow()
        row.mouse {
            moveTo(row.at(500f, 160f))
            press()
            moveTo(row.at(500f))
            moveTo(row.at(520f))
            moveTo(row.at(520f, 120f))
            moveTo(row.at(520f, 160f))
            release()
        }
        row.settle()
        assertEquals(0, row.arrowCount())
    }

    @Test
    fun `a touch tap on a button opens the card under it`() = runComposeUiTest {
        val row = shownRow()
        row.touch {
            down(row.at(NEXT_X))
            up()
        }
        row.settle()
        assertEquals(listOf(4L), row.cardClicks)
        row.assertOnlyFocusScrolled()
    }

    @Test
    fun `a touch swipe from a button scrolls the row`() = runComposeUiTest {
        val row = shownRow()
        row.touch {
            down(row.at(NEXT_X))
            repeat(5) { moveBy(row.at(-60f) - row.at(0f), delayMillis = 50) }
            up()
        }
        row.settle()
        assertTrue(row.start(1) < 100f, "card 1 moved from 264: ${row.start(1)}")
        assertEquals(emptyList(), row.cardClicks)
    }

    @Test
    fun `a sideways wheel over a button scrolls the row`() = runComposeUiTest {
        val row = shownRow()
        row.mouse {
            moveTo(row.at(NEXT_X))
            // Three notches: Compose scrolls 10 dp for each on macOS, and more on Linux and Windows.
            scroll(3f, ScrollWheel.Horizontal)
        }
        row.settle()
        assertTrue(row.start(0) < 0f, "card 0 moved from 16: ${row.start(0)}")
    }

    @Test
    fun `a mouse click on a button steps and does not open the card`() = runComposeUiTest {
        val row = shownRow()
        row.click(NEXT_X)
        row.settle()
        row.assertStart(3, CLEAR_START, "the row stepped")
        assertEquals(emptyList(), row.cardClicks)
    }

    @Test
    fun `holding the mouse down on a button draws the press ripple until it leaves`() = runComposeUiTest {
        val row = shownRow()
        row.mouse { moveTo(row.at(NEXT_X)) }
        row.settle()
        val hovered = row.buttonColor(NEXT_X)
        row.mouse { press() }
        row.settle()
        assertFalse(channelsNearlyEqual(hovered, row.buttonColor(NEXT_X)), "pressed")
        row.mouse { moveTo(row.at(900f)) }
        row.settle()
        assertTrue(channelsNearlyEqual(row.restingFill, row.buttonColor(NEXT_X)), "left while pressed")
        row.mouse { release() }
    }

    @Test
    fun `a press released off the button does nothing`() = runComposeUiTest {
        val row = shownRow()
        row.mouse {
            moveTo(row.at(NEXT_X))
            press()
            moveTo(row.at(900f))
            release()
        }
        row.settle()
        row.mouse {
            moveTo(row.at(NEXT_X))
            press()
            moveTo(row.at(900f))
            moveTo(row.at(NEXT_X))
            release()
        }
        row.settle()
        row.assertStart(0, 16f, "the row did not step")
        assertEquals(emptyList(), row.cardClicks)
    }

    /** A screen that is leaving takes presses this way, and may be back before the release. */
    @Test
    fun `a press a parent has already taken does nothing`() = runComposeUiTest {
        var parentTakesInput = false
        val parent = Modifier.pointerInput(Unit) {
            awaitPointerEventScope {
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    if (parentTakesInput) event.changes.forEach { it.consume() }
                }
            }
        }
        val row = RowArrowsHost(this, count = 12, hostModifier = parent)
        row.show()
        row.mouse { moveTo(row.at(NEXT_X)) }
        row.settle()
        val hovered = row.buttonColor(NEXT_X)
        parentTakesInput = true
        row.mouse { press() }
        parentTakesInput = false
        row.settle()
        val held = row.buttonColor(NEXT_X)
        row.mouse { release() }
        row.settle()
        row.assertStart(0, 16f, "the row did not step")
        assertTrue(channelsNearlyEqual(hovered, held), "no ripple: hovered $hovered, held $held")
    }

    @Test
    fun `a press that starts on a card and ends on a button does not step`() = runComposeUiTest {
        val row = shownRow()
        row.mouse {
            press()
            moveTo(row.at(NEXT_X))
            release()
        }
        row.settle()
        row.assertStart(0, 16f, "the row did not step")
    }

    @Test
    fun `a secondary click on a button does not step`() = runComposeUiTest {
        val row = shownRow()
        row.mouse {
            moveTo(row.at(NEXT_X))
            press(MouseButton.Secondary)
            release(MouseButton.Secondary)
        }
        row.settle()
        row.assertStart(0, 16f, "the row did not step")
    }

    /** 16 dp off the centre both ways is inside the button's 40 dp square and 22.6 dp from its centre. */
    @Test
    fun `the corner outside the circle belongs to the card`() = runComposeUiTest {
        val row = shownRow()
        row.mouse { moveTo(row.at(NEXT_X)) }
        row.settle()
        assertFalse(channelsNearlyEqual(row.restingFill, row.buttonColor(NEXT_X)), "the circle has a hover layer")

        row.mouse { moveTo(row.at(CORNER_X, CORNER_Y)) }
        row.settle()
        assertTrue(channelsNearlyEqual(row.restingFill, row.buttonColor(NEXT_X)), "the corner has no hover layer")
        row.click(CORNER_X, CORNER_Y)
        row.settle()
        assertEquals(listOf(4L), row.cardClicks)
        row.assertOnlyFocusScrolled()
    }

    @Test
    fun `moving to the corner lets go of the button held at the end`() = runComposeUiTest {
        val row = shownRow(count = 8)
        repeat(2) { row.step(NEXT_X) }
        assertEquals(2, row.arrowCount(), "next stays, disabled, under the mouse")
        row.mouse { moveTo(row.at(CORNER_X, CORNER_Y)) }
        row.settle()
        assertEquals(1, row.arrowCount(), "only previous is left")
    }

    private companion object {
        const val CORNER_X = NEXT_X + 16f
        const val CORNER_Y = MIDDLE_Y + 16f
    }
}
