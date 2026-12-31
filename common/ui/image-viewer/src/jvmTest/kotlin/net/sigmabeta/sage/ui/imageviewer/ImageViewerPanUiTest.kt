@file:OptIn(ExperimentalTestApi::class)

package net.sigmabeta.sage.ui.imageviewer

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.test.withKeyDown
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Scrolling and panning an image, and switching it between its start scale and Real size. */
class ImageViewerPanUiTest {
    private val tall = listOf(item("a"), item("b", height = 1_000), item("c"))
    private val fitted = listOf(item("a"), item("b", width = 1_000, height = 500, startScale = 0.4f), item("c"))

    @Test
    fun `a small image is centred on its ground`() = runViewerTest {
        open(listOf(item("b", width = 100, height = 100)))
        assertEquals(Offset(150f, 250f), offset)
        awaitColor(GREEN)
        assertEquals(items.single().ground, colorAt(149, 300))
        assertEquals(GREEN, colorAt(150, 300))
    }

    @Test
    fun `a tall image opens at its top, scrolls to its end and doesn't move sideways`() = runViewerTest {
        open(tall)
        assertEquals(Offset.Zero, offset)
        dragSlowly(Offset(-30f, -150f))
        assertEquals(Offset(0f, -150f), offset)
        touch { swipeUp() }
        assertEquals(Offset(0f, -400f), offset)
        assertCurrent("b")
    }

    @Test
    fun `an image that was left opens at its top again`() = runViewerTest {
        open(tall)
        press(Key.MoveEnd)
        press(Key.DirectionRight)
        press(Key.DirectionLeft)
        assertEquals(Offset.Zero, offset)
    }

    @Test
    fun `keys scroll by a step, a page and to the ends`() = runViewerTest {
        open(listOf(item("b", height = 3_000)))
        press(Key.DirectionDown)
        assertEquals(-64f, offset.y)
        press(Key.DirectionUp)
        press(Key.Spacebar)
        assertEquals(-540f, offset.y)
        press(Key.PageDown)
        assertEquals(-1_080f, offset.y)
        press(Key.PageUp)
        assertEquals(-540f, offset.y)
        press(Key.MoveEnd)
        assertEquals(-2_400f, offset.y)
        press(Key.MoveHome)
        assertEquals(0f, offset.y)
    }

    @Test
    fun `the wheel scrolls, and never changes the image`() = runViewerTest {
        open(tall)
        stage.performMouseInput {
            moveTo(center)
            repeat(100) { scroll(1f) }
        }
        settle()
        assertEquals(Offset(0f, -400f), offset)
        assertCurrent("b")
    }

    @Test
    fun `the button switches to Real size around the middle of the display, and back`() = runViewerTest {
        open(fitted, barsVisible = true)
        assertFalse(state.isRealSize)
        assertEquals(Offset(0f, 200f), offset)

        ui.onNodeWithText("Real size").performClick()
        settle()
        assertTrue(state.isRealSize)
        assertEquals(Offset(-300f, 50f), offset)
        assertEquals(listOf(true), sent<ImageViewerAction.RealSizeToggled>().map { it.isRealSize })

        ui.onNodeWithText("Fit").performClick()
        settle()
        assertEquals(Offset(0f, 200f), offset)
    }

    @Test
    fun `Real size holds from image to image`() = runViewerTest {
        open(fitted)
        ui.runOnIdle { state.toggleRealSize() }
        press(Key.DirectionRight)
        assertTrue(state.startsAtRealSize)
        press(Key.DirectionLeft)
        assertTrue(state.isRealSize)
        assertFalse(state.startsAtRealSize)
    }

    @Test
    fun `a pan stops at the edge, and only a new drag there moves on`() = runViewerTest {
        open(fitted)
        ui.runOnIdle { state.toggleRealSize() }
        settle()

        dragSlowly(Offset(-1_500f, 0f))
        assertEquals(-600f, offset.x)
        assertCurrent("b")
        dragSlowly(Offset(-250f, 0f))
        assertCurrent("c")
    }

    @Test
    fun `at one edge a drag to the other side still pans`() = runViewerTest {
        open(fitted)
        ui.runOnIdle { state.toggleRealSize() }
        settle()
        dragSlowly(Offset(-1_500f, 0f))
        dragSlowly(Offset(100f, 0f))
        assertEquals(-500f, offset.x)
        assertCurrent("b")
    }

    @Test
    fun `shift with an arrow pans, and an arrow alone moves on even while panned`() = runViewerTest {
        open(fitted)
        ui.runOnIdle { state.toggleRealSize() }
        settle()
        stage.performKeyInput { withKeyDown(Key.ShiftLeft) { pressKey(Key.DirectionRight) } }
        settle()
        assertEquals(-364f, offset.x)
        press(Key.DirectionRight)
        assertCurrent("c")
    }
}
