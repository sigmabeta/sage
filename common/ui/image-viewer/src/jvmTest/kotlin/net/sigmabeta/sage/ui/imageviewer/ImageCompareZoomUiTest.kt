@file:OptIn(ExperimentalTestApi::class)

package net.sigmabeta.sage.ui.imageviewer

import androidx.compose.material3.darkColorScheme
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.click
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pinch
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.swipe
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.withKeyDown
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Zooming and panning, and what keeps the scale and the place. */
class ImageCompareZoomUiTest {
    private val fit = Offset(8f, 8f)

    /** Twice fit, around the middle of the stage. */
    private val twice = Offset(-184f, -180f)

    private fun CompareScene.zoomToTwice() {
        awaitShown()
        ui.runOnIdle { state.zoomInSteps(2f) }
        settle()
        assertAt(2f, twice)
    }

    @Test
    fun `the button goes through the changes and back to fit`() = runCompareTest {
        open()
        awaitShown()
        assertAt(1f, fit)
        ui.onNodeWithContentDescription("Zoom").performClick()
        settle()
        assertAt(4f, Offset.Zero)
        assertTrue(state.isZoomed)
        press(Key.Z)
        assertAt(4f, Offset(200f - 320 * 4, 196f - 210 * 4))
        press(Key.Z)
        assertAt(1f, fit)
        assertFalse(state.isZoomed)
        assertEquals(listOf("b", "b"), sent<ImageCompareAction.ZoomedToChange>().map { it.key })
    }

    @Test
    fun `it starts over once the reader has panned, and goes on after a flip`() = runCompareTest {
        open()
        awaitShown()
        press(Key.Z)
        tap()
        press(Key.Z)
        val second = Offset(200f - 320 * 4, 196f - 210 * 4)
        assertAt(4f, second)
        press(Key.DirectionUp)
        press(Key.Z)
        assertAt(4f, Offset.Zero)
    }

    @Test
    fun `without changed areas it stays`() = runCompareTest {
        open(listOf(comparison("b", areas = emptyList())))
        awaitShown()
        press(Key.Z)
        assertAt(1f, fit)
        assertEquals(emptyList(), actions.toList())
    }

    @Test
    fun `plus, minus and zero zoom around the middle`() = runCompareTest {
        open()
        press(Key.Plus)
        assertAt(1.25f, Offset(200f - 240f, 196f - 235f))
        press(Key.Equals)
        assertEquals(1.5625f, scale)
        press(Key.Minus)
        press(Key.Minus)
        assertAt(1f, fit)
        press(Key.NumPadAdd)
        press(Key.Zero)
        assertAt(1f, fit)
        repeat(20) { press(Key.Plus) }
        assertEquals(16f, scale, "the images have one pixel for each dp")
    }

    @Test
    fun `quick presses of plus add up`() = runCompareTest {
        open()
        ui.mainClock.autoAdvance = false
        repeat(3) {
            stage.performKeyInput { pressKey(Key.Plus, pressDurationMillis = 20) }
            ui.mainClock.advanceTimeByFrame()
        }
        settle()
        assertEquals(1.953125f, scale, absoluteTolerance = 0.001f)
    }

    @Test
    fun `a pinch zooms around the fingers, and doesn't flip`() = runCompareTest {
        open()
        touch { pinch(Offset(150f, 196f), Offset(100f, 196f), Offset(250f, 196f), Offset(300f, 196f)) }
        // The fingers of a test move one after the other.
        assertAt(2f, twice, tolerance = 1f)
        assertEquals(emptyList(), actions.toList())
    }

    @Test
    fun `a pinch that ends near fit is fit`() = runCompareTest {
        open()
        touch { pinch(Offset(150f, 196f), Offset(149f, 196f), Offset(250f, 196f), Offset(251f, 196f)) }
        assertFalse(state.isZoomed)
        touch { swipeLeft() }
        assertCurrent("c")
    }

    @Test
    fun `the finger that stays after a pinch pans without a jump, and neither taps nor swipes`() = runCompareTest {
        open()
        zoomToTwice()
        touch {
            down(0, Offset(100f, 100f))
            down(1, Offset(300f, 300f))
            moveBy(1, Offset(0f, 0f))
            up(0)
            moveBy(1, Offset(-10f, -20f))
            up(1)
        }
        assertAt(2f, twice + Offset(-10f, -20f))
        press(Key.Zero)
        touch {
            down(0, Offset(100f, 100f))
            down(1, Offset(300f, 300f))
            up(0)
            repeat(10) { moveBy(1, Offset(-25f, 0f)) }
            up(1)
        }
        assertCurrent("b")
        assertEquals(CompareShow.AFTER, state.show)
    }

    @Test
    fun `a second finger cancels a tap and a swipe`() = runCompareTest {
        open()
        touch {
            down(0, center)
            down(1, center + Offset(50f, 0f))
            up(1)
            up(0)
        }
        assertEquals(CompareShow.AFTER, state.show)
        touch {
            down(0, center)
            repeat(10) { moveBy(0, Offset(-25f, 0f)) }
            down(1, center)
            up(1)
            up(0)
        }
        assertCurrent("b")
        assertEquals(0f, state.moved)
        assertEquals(emptyList(), actions.toList())
    }

    @Test
    fun `ctrl or cmd with the wheel zooms around the pointer, the wheel alone pans`() = runCompareTest {
        open()
        for (modifier in listOf(Key.CtrlLeft, Key.MetaLeft)) {
            stage.performKeyInput { keyDown(modifier) }
            stage.performMouseInput {
                moveTo(Offset(108f, 108f))
                scroll(-1f)
            }
            stage.performKeyInput { keyUp(modifier) }
            settle()
            // The point 100, 100 of the image stays under the pointer.
            assertAt(1.25f, Offset(108f - 125f, 108f - 125f))
            press(Key.Zero)
        }
        stage.performMouseInput { scroll(1f) }
        settle()
        assertAt(1f, fit)
        zoomToTwice()
        stage.performMouseInput { repeat(100) { scroll(1f) } }
        settle()
        assertAt(2f, Offset(-184f, 392f - 752f))
        assertCurrent("b")
    }

    @Test
    fun `a drag pans a zoomed image to its edge, and a swipe there goes nowhere`() = runCompareTest {
        open()
        zoomToTwice()
        dragSlowly(Offset(-50f, 30f))
        assertAt(2f, twice + Offset(-50f, 30f))
        dragSlowly(Offset(-1_000f, 0f))
        assertEquals(400f - 768f, offset.x)
        touch { swipeLeft() }
        assertCurrent("b")
        press(Key.DirectionRight)
        assertCurrent("c")
        assertAt(1f, fit)
        press(Key.DirectionLeft)
        assertAt(1f, fit)
    }

    @Test
    fun `the keys pan as in the viewer`() = runCompareTest {
        open()
        zoomToTwice()
        press(Key.DirectionDown)
        assertAt(2f, twice + Offset(0f, -64f))
        stage.performKeyInput { withKeyDown(Key.ShiftLeft) { pressKey(Key.DirectionRight) } }
        settle()
        assertAt(2f, twice + Offset(-64f, -64f))
        press(Key.MoveHome)
        assertEquals(0f, offset.y)
        press(Key.PageDown)
        assertEquals(-0.9f * STAGE_HEIGHT, offset.y, absoluteTolerance = 0.1f)
        press(Key.MoveEnd)
        assertEquals(STAGE_HEIGHT - 752f, offset.y)
        assertCurrent("b")
    }

    @Test
    fun `the place is the same through a flip, both, the highlight and another image of the same size`() =
        runCompareTest {
            open()
            zoomToTwice()
            dragSlowly(Offset(-50f, 30f))
            val place = twice + Offset(-50f, 30f)
            tap()
            assertAt(2f, place)
            press(Key.H)
            assertAt(2f, place)
            press(Key.H)
            press(Key.B)
            assertEquals(2f, scale)
            // The point in the middle of the stage is in the middle of each pane, 199 by 360.
            assertAt(2f, place - Offset(200f, 196f) + Offset(99.5f, 180f))
            press(Key.B)
            assertAt(2f, place)

            items = listOf(
                comparison("a"),
                comparison("b", compared("blue"), compared("blue"), listOf(SECOND_AREA), darkColorScheme()),
                comparison("c"),
            )
            settle()
            awaitColor(BLUE)
            assertAt(2f, place)
        }

    @Test
    fun `images of another size start at fit, also when the first come back`() = runCompareTest {
        open()
        zoomToTwice()
        items = listOf(comparison("b", compared("b-old", width = 192), compared("b-new", width = 192)))
        settle()
        assertAt(1f, Offset(104f, 8f))
        items = THREE_COMPARISONS
        settle()
        assertAt(1f, fit)
    }

    @Test
    fun `a drag in both moves both`() = runCompareTest {
        open(show = CompareShow.BOTH)
        awaitShown()
        press(Key.Z)
        // 199 by 360: 199 / 88 = 2.26.
        assertEquals(199f / 88f, scale, absoluteTolerance = 0.001f)
        val before = offset
        dragSlowly(Offset(-30f, -40f), start = Offset(350f, 200f))
        assertAt(199f / 88f, before + Offset(-30f, -40f))
        assertEquals(CompareShow.BOTH, state.show)
    }

    @Test
    fun `a drag takes over from a zoom, and a tap lets it go on`() = runCompareTest {
        open()
        awaitShown()
        ui.mainClock.autoAdvance = false
        ui.runOnIdle { state.zoomToChange() }
        ui.mainClock.advanceTimeBy(100)
        stage.performTouchInput { click(center) }
        settle()
        assertEquals(CompareShow.BEFORE, state.show)
        assertAt(4f, Offset.Zero)

        ui.runOnIdle { state.zoomToFit() }
        ui.mainClock.advanceTimeBy(100)
        stage.performTouchInput {
            down(center)
            repeat(5) { moveBy(Offset(0f, -10f)) }
        }
        val caught = scale
        assertTrue(caught > 1f && caught < 4f, "was $caught")
        ui.mainClock.advanceTimeBy(500)
        assertEquals(caught, scale)
        stage.performTouchInput { up() }
        settle()
        assertEquals(caught, scale)
    }

    @Test
    fun `ctrl with the wheel right after the wheel zooms, and the rest of the scroll doesn't pan on`() =
        runCompareTest {
            open()
            zoomToTwice()
            ui.mainClock.autoAdvance = false
            stage.performMouseInput {
                moveTo(center)
                scroll(1f)
            }
            // Until it pans, and no longer: the next turn comes while it still does.
            ui.mainClock.advanceTimeUntil { state.offsetOf(items[1]).y < twice.y }
            stage.performKeyInput { keyDown(Key.CtrlLeft) }
            stage.performMouseInput { scroll(-1f) }
            val zoomed = offset
            assertEquals(2.5f, scale, absoluteTolerance = 0.001f)
            settle()
            assertAt(2.5f, zoomed)

            stage.performKeyInput { keyUp(Key.CtrlLeft) }
            stage.performMouseInput { scroll(1f) }
            settle()
            assertTrue(offset.y < zoomed.y, "the wheel pans again")
        }

    @Test
    fun `the page never gets the wheel with ctrl, also when there is nothing to zoom`() = runCompareTest {
        open()
        fun turn(by: Float) {
            consumed.clear()
            stage.performKeyInput { keyDown(Key.CtrlLeft) }
            stage.performMouseInput {
                moveTo(center)
                scroll(by)
            }
            stage.performKeyInput { keyUp(Key.CtrlLeft) }
            settle()
            assertEquals(listOf(true), consumed.filter { it.first == PointerEventType.Scroll }.map { it.second })
        }
        turn(1f)
        ui.runOnIdle { state.zoomInSteps(100f) }
        settle()
        assertEquals(16f, scale)
        turn(-1f)
        items = emptyList()
        settle()
        turn(-1f)
    }

    @Test
    fun `the page gets nothing of a pinch from the second finger on, also when it doesn't move`() = runCompareTest {
        open()
        stage.performTouchInput { down(0, Offset(100f, 100f)) }
        consumed.clear()
        stage.performTouchInput {
            down(1, Offset(300f, 300f))
            moveBy(1, Offset(20f, 20f))
            up(0)
            moveBy(1, Offset(5f, 5f))
            up(1)
        }
        settle()
        assertTrue(consumed.size >= 5)
        assertEquals(emptyList(), consumed.filterNot { it.second })
    }

    @Test
    fun `a pan that the system takes away stays there, without a fling`() = runCompareTest {
        open()
        zoomToTwice()
        takesGestureAway = true
        touch { swipe(center, center + Offset(0f, 60f), durationMillis = 60) }
        // All of the way but the touch slop.
        assertTrue(offset.y in twice.y..twice.y + 60f, "was $offset")
        assertEquals(2f, scale)
    }
}
