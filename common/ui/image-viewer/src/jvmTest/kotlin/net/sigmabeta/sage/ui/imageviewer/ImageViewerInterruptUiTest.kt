@file:OptIn(ExperimentalTestApi::class)

package net.sigmabeta.sage.ui.imageviewer

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.unit.IntSize
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

/** Whatever cuts a move from "b" to "c" short, an image ends up in its place. */
class ImageViewerInterruptUiTest {
    private val items = listOf(
        item("a"),
        item("b", height = 1_000),
        item("c", width = 1_000, height = 2_000, startScale = 0.4f),
        item("d"),
    )

    /** Stops the clock 100 ms into the move. */
    private fun ViewerScene.openMidMove() {
        open(this@ImageViewerInterruptUiTest.items)
        ui.mainClock.autoAdvance = false
        ui.runOnIdle { state.goForward() }
        ui.mainClock.advanceTimeBy(100)
        assertNotEquals(0f, state.moved, "the move must be under way")
    }

    private fun ViewerScene.assertInPlace(name: String) {
        settle()
        assertCurrent(name)
        assertEquals(0f, state.moved)
    }

    @Test
    fun `a change of scale`() = runViewerTest {
        openMidMove()
        ui.runOnIdle { state.toggleRealSize() }
        assertInPlace("c")
        assertTrue(state.isRealSize)
        assertEquals(Offset(-300f, -450f), offset)
    }

    @Test
    fun `a change of scale and back`() = runViewerTest {
        openMidMove()
        ui.runOnIdle { state.toggleRealSize() }
        ui.mainClock.advanceTimeBy(100)
        ui.runOnIdle { state.toggleRealSize() }
        assertInPlace("c")
        assertFalse(state.isRealSize)
        assertEquals(0.4f, state.scale)
    }

    @Test
    fun `another move`() = runViewerTest {
        openMidMove()
        ui.runOnIdle { state.goBack() }
        ui.mainClock.advanceTimeBy(100)
        ui.runOnIdle { state.goBack() }
        assertInPlace("a")
    }

    @Test
    fun `a finger that catches the image and lifts`() = runViewerTest {
        openMidMove()
        stage.performTouchInput { down(center) }
        val caught = state.moved
        ui.mainClock.advanceTimeBy(500)
        assertEquals(caught, state.moved, "the finger holds it")
        stage.performTouchInput { up() }
        assertInPlace("c")
        assertFalse(state.barsVisible, "it was no tap")
    }

    @Test
    fun `a finger that catches the image and is taken away`() = runViewerTest {
        openMidMove()
        stage.performTouchInput { down(center) }
        val caught = state.moved
        ui.mainClock.advanceTimeBy(500)
        assertEquals(caught, state.moved, "the finger holds it")
        // Another density starts the gestures anew, with the finger still down.
        density = 1.01f
        assertInPlace("c")
    }

    @Test
    fun `a finger that catches the image and drags it`() = runViewerTest {
        openMidMove()
        dragSlowly(Offset(0f, 60f))
        assertInPlace("c")
    }

    @Test
    fun `a key that scrolls`() = runViewerTest {
        openMidMove()
        stage.performKeyInput { pressKey(Key.DirectionDown) }
        assertInPlace("c")
        assertEquals(-64f, offset.y)
    }

    @Test
    fun `the wheel`() = runViewerTest {
        openMidMove()
        stage.performMouseInput {
            moveTo(center)
            repeat(100) { scroll(1f) }
        }
        assertInPlace("c")
        assertEquals(-200f, offset.y)
    }

    @Test
    fun `a list that changes around the image, and one without it`() = runViewerTest {
        openMidMove()
        items = this@ImageViewerInterruptUiTest.items.drop(2)
        ui.mainClock.advanceTimeByFrame()
        assertInPlace("c")

        ui.runOnIdle { state.goForward() }
        ui.mainClock.advanceTimeBy(100)
        items = this@ImageViewerInterruptUiTest.items.take(1)
        ui.mainClock.advanceTimeByFrame()
        assertInPlace("a")
    }

    @Test
    fun `another size of the window`() = runViewerTest {
        openMidMove()
        windowSize = IntSize(300, HEIGHT)
        assertInPlace("c")
        assertEquals(0f, offset.x, "it opened at its left edge")
    }

    @Test
    fun `a fling from a drag that a key interrupted, and a finger that catches the image then`() = runViewerTest {
        open(this@ImageViewerInterruptUiTest.items)
        ui.mainClock.autoAdvance = false
        stage.performTouchInput {
            down(center)
            repeat(5) { moveBy(Offset(0f, -30f)) }
        }
        ui.runOnIdle { state.goForward() }
        ui.mainClock.advanceTimeBy(50)
        stage.performTouchInput {
            repeat(3) { moveBy(Offset(0f, -30f)) }
            up()
        }
        ui.mainClock.advanceTimeByFrame()
        assertNotEquals(0f, state.moved, "the move must be under way")

        stage.performTouchInput { down(center) }
        val caught = state.moved
        ui.mainClock.advanceTimeBy(500)
        assertEquals(caught, state.moved, "the finger holds it")
        stage.performTouchInput { up() }
        assertInPlace("c")
    }

    @Test
    fun `the viewer leaving the composition and coming back`() = runViewerTest {
        openMidMove()
        ui.runOnIdle { state.toggleRealSize() }
        ui.mainClock.advanceTimeBy(100)
        isViewerShown = false
        settle()
        isViewerShown = true
        assertInPlace("c")
        assertEquals(1f, state.scale)
        assertEquals(1_000f, state.placeOf(items[2]).image.width)
    }
}
