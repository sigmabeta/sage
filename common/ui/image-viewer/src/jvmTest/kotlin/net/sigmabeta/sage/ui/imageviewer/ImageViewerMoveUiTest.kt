@file:OptIn(ExperimentalTestApi::class)

package net.sigmabeta.sage.ui.imageviewer

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeRight
import androidx.compose.ui.test.withKeyDown
import kotlin.test.Test
import kotlin.test.assertEquals

/** Moving from image to image: drags, buttons, keys and the ends of the list. */
class ImageViewerMoveUiTest {
    @Test
    fun `a swipe moves to the next image and back, and says so`() = runViewerTest {
        open()
        awaitColor(GREEN)

        touch { swipeLeft() }
        assertCurrent("c")
        awaitColor(BLUE)
        touch { swipeRight() }
        assertCurrent("b")
        assertEquals(listOf("c", "b"), sent<ImageViewerAction.CurrentChanged>().map { it.key })
    }

    @Test
    fun `a slow drag follows the finger, and moves on only past half the width`() = runViewerTest {
        open()
        dragSlowly(Offset(-180f, 0f))
        assertCurrent("b")
        assertEquals(0f, state.moved)

        dragSlowly(Offset(-220f, 0f))
        assertCurrent("c")
        assertEquals(0f, state.moved)
    }

    @Test
    fun `one drag never moves more than one image`() = runViewerTest {
        open(listOf(item("b"), item("a"), item("c")))
        dragSlowly(Offset(-1_500f, 0f), start = Offset(390f, 300f))
        assertCurrent("a")
    }

    @Test
    fun `a drag past the last image springs back`() = runViewerTest {
        open(listOf(item("a"), item("b")))
        touch { swipeLeft() }
        assertCurrent("b")
        assertEquals(0f, state.moved)
        assertEquals(emptyList(), sent<ImageViewerAction.CurrentChanged>())
    }

    @Test
    fun `the panel's buttons move, and are disabled at the ends`() = runViewerTest {
        open(barsVisible = true)
        ui.onNodeWithContentDescription("Previous").assertIsEnabled()
        ui.onNodeWithContentDescription("Next").assertIsEnabled().performClick()
        settle()
        assertCurrent("c")
        ui.onNodeWithContentDescription("Next").assertIsNotEnabled()

        ui.onNodeWithContentDescription("Previous").performClick()
        ui.onNodeWithContentDescription("Previous").performClick()
        settle()
        assertCurrent("a")
        ui.onNodeWithContentDescription("Previous").assertIsNotEnabled()
    }

    @Test
    fun `left and right move, and a browser's own shortcut doesn't`() = runViewerTest {
        open()
        press(Key.DirectionRight)
        assertCurrent("c")
        press(Key.DirectionRight)
        assertCurrent("c")
        press(Key.DirectionLeft)
        assertCurrent("b")

        stage.performKeyInput { withKeyDown(Key.AltLeft) { pressKey(Key.DirectionLeft) } }
        settle()
        assertCurrent("b")
    }

    @Test
    fun `without motion a move is immediate`() = runViewerTest {
        open(animationScale = 0f)
        ui.mainClock.autoAdvance = false
        stage.performKeyInput { pressKey(Key.DirectionRight) }
        ui.mainClock.advanceTimeByFrame()
        ui.mainClock.advanceTimeByFrame()
        assertCurrent("c")
        assertEquals(0f, state.moved)
    }

    @Test
    fun `the image stays when the list changes around it, and the nearest follows when it goes`() = runViewerTest {
        open()
        items = listOf(item("b"), item("c"))
        settle()
        assertCurrent("b")

        items = listOf(item("a"), item("c"))
        settle()
        assertCurrent("a")
        assertEquals(listOf("a"), sent<ImageViewerAction.CurrentChanged>().map { it.key })
    }

    @Test
    fun `the neighbours load ahead, and a distant image is let go`() = runViewerTest {
        val items = listOf("b", "a", "c").map(::item)
        open(items)
        awaitColor(GREEN)
        assertEquals(setOf("b", "a"), images.requests.toSet())

        press(Key.DirectionRight)
        press(Key.DirectionRight)
        awaitColor(BLUE)
        assertEquals(1, images.requests.count { it == "b" })
        press(Key.DirectionLeft)
        ui.waitUntil(timeoutMillis = 5_000) { images.requests.count { it == "b" } == 2 }
        assertEquals(1, images.requests.count { it == "a" }, "the image in between was kept")
    }
}
