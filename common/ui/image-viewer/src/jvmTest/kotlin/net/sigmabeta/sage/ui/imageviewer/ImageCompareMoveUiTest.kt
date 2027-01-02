@file:OptIn(ExperimentalTestApi::class)

package net.sigmabeta.sage.ui.imageviewer

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeRight
import androidx.compose.ui.test.withKeyDown
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.persistentMapOf
import kotlinx.collections.immutable.toImmutableList
import net.sigmabeta.sage.appcomm.SageAction
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

/** Going from one comparison to another, loading, failing, and lists that change. */
class ImageCompareMoveUiTest {
    private fun CompareScene.currents() = sent<ImageCompareAction.CurrentChanged>().map { it.key }

    @Test
    fun `a swipe at fit goes to the next comparison and back`() = runCompareTest {
        open()
        touch { swipeLeft() }
        assertCurrent("c")
        touch { swipeRight() }
        assertCurrent("b")
        assertEquals(listOf("c", "b"), currents())
        assertEquals(emptyList(), sent<ImageCompareAction.ShowChanged>(), "a swipe is no tap")
    }

    @Test
    fun `a slow drag moves on only past half the width, and springs back at the end`() = runCompareTest {
        open()
        dragSlowly(Offset(-180f, 0f))
        assertCurrent("b")
        assertEquals(0f, state.moved)
        dragSlowly(Offset(-220f, 0f))
        assertCurrent("c")
        touch { swipeLeft() }
        assertCurrent("c")
        assertEquals(0f, state.moved)
    }

    @Test
    fun `a gesture that the system takes away is neither a swipe nor a tap`() = runCompareTest {
        open()
        takesGestureAway = true
        touch { swipeLeft() }
        dragSlowly(Offset(-300f, 0f), start = Offset(390f, 196f))
        tap()
        assertCurrent("b")
        assertEquals(0f, state.moved)
        assertEquals(emptyList(), actions.toList())
        takesGestureAway = false
        touch { swipeLeft() }
        assertCurrent("c")
    }

    @Test
    fun `an upright drag at fit does nothing`() = runCompareTest {
        open()
        dragSlowly(Offset(20f, -150f))
        assertCurrent("b")
        assertAt(1f, Offset(8f, 8f))
        assertEquals(emptyList(), actions)
    }

    @Test
    fun `the old version becomes the new one, and says so`() = runCompareTest {
        open()
        press(Key.Spacebar)
        actions.clear()
        press(Key.DirectionRight)
        assertEquals(
            listOf(ImageCompareAction.CurrentChanged("c"), ImageCompareAction.ShowChanged(CompareShow.AFTER)),
            actions.toList(),
        )
        awaitColor(GREEN)
    }

    @Test
    fun `the comparison on its way out stays as it was`() = runCompareTest {
        open()
        press(Key.Spacebar)
        ui.mainClock.autoAdvance = false
        ui.runOnIdle { state.goForward() }
        ui.mainClock.advanceTimeBy(60)
        assertNotEquals(0f, state.moved)
        assertEquals(RED, pixels()[12, 196])
    }

    @Test
    fun `both and the highlight stay`() = runCompareTest {
        open(show = CompareShow.BOTH)
        awaitShown()
        press(Key.H)
        press(Key.DirectionRight)
        assertEquals(CompareShow.BOTH, state.shown)
        assertTrue(state.isHighlightOn)
    }

    @Test
    fun `the buttons move, and are disabled at the ends`() = runCompareTest {
        open()
        ui.onNodeWithContentDescription("Next").performClick()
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
    fun `without motion a move and a zoom are immediate`() = runCompareTest {
        open(animationScale = 0f)
        awaitShown()
        ui.mainClock.autoAdvance = false
        ui.runOnIdle { state.goForward() }
        assertEquals(0f, state.moved)
        ui.runOnIdle { state.zoomInSteps(2f) }
        assertEquals(2f, scale)
    }

    @Test
    fun `an app's keys choose an option or send an action, and a shortcut does neither`() = runCompareTest {
        val options = listOf("s", "m", "l").map { ComparePickerOption(it, it) }.toImmutableList()
        pickers = persistentListOf(ComparePicker("size", "M", "Size", options, selectedId = "m", key = Key.D))
        keyActions = persistentMapOf(Key.T to SageAction.Resume)
        open()
        press(Key.D)
        stage.performKeyInput { withKeyDown(Key.ShiftLeft) { pressKey(Key.D) } }
        assertEquals(listOf("l", "s"), sent<ImageCompareAction.PickerSelected>().map { it.optionId })
        pickers = persistentListOf(pickers.single().copy(selectedId = "l"))
        press(Key.D)
        assertEquals(2, sent<ImageCompareAction.PickerSelected>().size, "there is none after the last")
        press(Key.T)
        assertEquals(1, sent<SageAction.Resume>().size)
        actions.clear()
        stage.performKeyInput {
            withKeyDown(Key.CtrlLeft) {
                listOf(Key.T, Key.D, Key.F, Key.Z, Key.DirectionRight).forEach { pressKey(it) }
            }
        }
        settle()
        assertEquals(emptyList(), actions.toList())
    }

    @Test
    fun `both images of the neighbours load ahead, and distant ones are let go`() = runCompareTest {
        open(listOf("b", "a", "c").map { comparison(it) })
        ui.waitUntil(timeoutMillis = 5_000) { images.requests.size == 4 }
        assertEquals(setOf("b-old", "b-new", "a-old", "a-new"), images.requests.toSet())
        press(Key.DirectionRight)
        press(Key.DirectionRight)
        press(Key.DirectionLeft)
        ui.waitUntil(timeoutMillis = 5_000) { images.requests.count { it == "b-old" } == 2 }
        assertEquals(1, images.requests.count { it == "a-old" }, "the one in between was kept")
    }

    @Test
    fun `a flip to an image that is still loading shows a placeholder in its place`() = runCompareTest {
        images.pending += "b-old"
        open()
        awaitColor(GREEN)
        assertTrue(state.isImageShown)
        press(Key.Spacebar)
        assertFalse(state.isImageShown)
        ui.onNodeWithContentDescription("Zoom").assertIsNotEnabled()
        val placeholder = placeOf(IMAGE_COMPARE_LOADING_TAG)
        assertEquals(Offset(8f, 8f), placeholder.topLeft)
        assertEquals(FIT_WIDTH.toFloat(), placeholder.width)
        press(Key.Spacebar)
        assertTrue(state.isImageShown)
    }

    @Test
    fun `an image that failed says so for its side alone, and is loaded again`() = runCompareTest {
        images.failing += "b-old"
        open()
        awaitColor(GREEN)
        press(Key.Spacebar)
        ui.waitUntil(timeoutMillis = 5_000) { showsText("Kaputt") }
        assertFalse(state.isImageShown)
        images.failing.clear()
        ui.onNodeWithText("Nochmal").performClick()
        awaitColor(RED)
        assertEquals(listOf("b"), sent<ImageCompareAction.Retry>().map { it.key })
        assertEquals(CompareShow.BEFORE, state.shown, "the button's tap is its own")
        assertEquals(1, images.requests.count { it == "b-new" })
    }

    @Test
    fun `generated pictures load nothing, and can be highlighted`() = runCompareTest {
        areFake = true
        open()
        assertTrue(state.isImageShown)
        press(Key.H)
        assertTrue(state.isHighlightOn)
        assertEquals(emptyList(), images.requests.toList())
    }

    @Test
    fun `with both shown one that failed doesn't hide the other`() = runCompareTest {
        images.failing += "b-old"
        open(show = CompareShow.BOTH)
        ui.waitUntil(timeoutMillis = 5_000) { showsText("Kaputt") }
        awaitColor(GREEN, x = 300, y = 212)
        assertFalse(state.isImageShown)
        touch { swipeLeft() }
        assertCurrent("c")
    }

    @Test
    fun `without items there is a bare ground and nothing to do, until they come`() = runCompareTest {
        pickers = persistentListOf(sizePicker())
        open(emptyList())
        listOf("Before", "After", "Both").forEach { ui.onNodeWithText(it).assertIsNotEnabled() }
        listOf("Highlight", "Zoom", "Next", "Previous").forEach {
            ui.onNodeWithContentDescription(it).assertIsNotEnabled()
        }
        ui.onNodeWithContentDescription("Size", substring = true).assertIsNotEnabled()
        tap()
        touch { swipeLeft() }
        listOf(Key.Spacebar, Key.B, Key.Z, Key.Plus, Key.DirectionDown, Key.DirectionRight, Key.D).forEach(::press)
        assertEquals(emptyList(), actions.toList())
        assertFalse(state.isImageShown)

        items = THREE_COMPARISONS
        awaitColor(GREEN)
        assertCurrent("b")
        assertEquals(emptyList(), actions.toList())
        press(Key.D)
        assertEquals(
            listOf("large"),
            sent<ImageCompareAction.PickerSelected>().map { it.optionId },
            "the picker's key works once there is an item",
        )
    }

    @Test
    fun `it stays when the list changes around it, and the nearest follows when it goes`() = runCompareTest {
        open()
        press(Key.Plus)
        items = listOf(comparison("b"), comparison("c"))
        settle()
        assertCurrent("b")
        assertEquals(1.25f, scale)

        items = listOf(comparison("a"), comparison("c"))
        settle()
        assertCurrent("a")
        assertEquals(1f, scale)
        assertEquals(listOf("a"), currents())
        assertEquals("Now a", news)
    }

    @Test
    fun `a move that is cut short ends in its place`() = runCompareTest {
        open(listOf("a", "b", "c", "d").map { comparison(it) })
        ui.mainClock.autoAdvance = false
        ui.runOnIdle { state.goForward() }
        ui.mainClock.advanceTimeBy(100)
        stage.performTouchInput { down(center) }
        val caught = state.moved
        ui.mainClock.advanceTimeBy(500)
        assertEquals(caught, state.moved, "the finger holds it")
        stage.performTouchInput { up() }
        settle()
        assertCurrent("c")
        assertEquals(0f, state.moved)
        ui.runOnIdle {
            state.goForward()
            state.goBack()
            state.goBack()
        }
        settle()
        assertCurrent("b")
        assertEquals(0f, state.moved)
    }
}
