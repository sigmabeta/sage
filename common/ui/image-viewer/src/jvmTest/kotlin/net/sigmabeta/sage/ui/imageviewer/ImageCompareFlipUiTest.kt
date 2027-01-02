@file:OptIn(ExperimentalTestApi::class)

package net.sigmabeta.sage.ui.imageviewer

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.MouseButton
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.performTouchInput
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Which version is shown: the flip, both, and comparisons with one image. */
class ImageCompareFlipUiTest {
    private fun CompareScene.assertShows(show: CompareShow) = assertEquals(show, state.shown)

    private fun CompareScene.shows() = sent<ImageCompareAction.ShowChanged>().map { it.show }

    @Test
    fun `it opens on the new version, and a tap, a click, space and F flip`() = runCompareTest {
        open()
        awaitColor(GREEN)
        tap()
        assertEquals(RED, pixels()[200, 196])
        stage.performMouseInput { click(center) }
        settle()
        assertEquals(GREEN, pixels()[200, 196])
        press(Key.Spacebar)
        assertEquals(RED, pixels()[200, 196])
        press(Key.F)
        assertEquals(GREEN, pixels()[200, 196])
        val (before, after) = CompareShow.entries
        assertEquals(listOf(before, after, before, after), shows())
    }

    @Test
    fun `a flip is there in the next frame, from an image that was decoded before`() = runCompareTest {
        open()
        awaitShown()
        assertEquals(1, images.requests.count { it == "b-old" })
        ui.mainClock.autoAdvance = false
        stage.performKeyInput { keyDown(Key.Spacebar) }
        ui.mainClock.advanceTimeByFrame()
        assertEquals(RED, pixels()[200, 196])
        assertTrue(state.isImageShown)
        assertEquals(1, images.requests.count { it == "b-old" })
    }

    @Test
    fun `two quick taps are two flips, and a long press is one`() = runCompareTest {
        open()
        touch {
            click(center)
            advanceEventTime(40)
            click(center)
        }
        assertEquals(listOf(CompareShow.BEFORE, CompareShow.AFTER), shows())
        touch {
            down(center)
            advanceEventTime(5_000)
            up()
        }
        assertShows(CompareShow.BEFORE)
    }

    @Test
    fun `holding space flips once`() = runCompareTest {
        open()
        stage.performKeyInput { keyDown(Key.Spacebar) }
        stage.performKeyInput { advanceEventTime(2_000) }
        stage.performKeyInput { keyUp(Key.Spacebar) }
        settle()
        assertEquals(listOf(CompareShow.BEFORE), shows())
    }

    @Test
    fun `only the mouse's main button flips`() = runCompareTest {
        open()
        stage.performMouseInput { click(center, MouseButton.Secondary) }
        settle()
        assertEquals(emptyList(), shows())
    }

    @Test
    fun `a tap during a move flips, and the move ends`() = runCompareTest {
        open()
        ui.mainClock.autoAdvance = false
        ui.runOnIdle { state.goForward() }
        ui.mainClock.advanceTimeBy(100)
        assertTrue(state.moved > 0f)
        stage.performTouchInput { click(center) }
        settle()
        assertCurrent("c")
        assertEquals(0f, state.moved)
        assertShows(CompareShow.BEFORE)
    }

    @Test
    fun `B shows both and goes back to the version that was shown last`() = runCompareTest {
        open()
        press(Key.B)
        assertShows(CompareShow.BOTH)
        // 199 wide, below names 32 high, with a line of one between.
        awaitColor(RED, x = 100, y = 212)
        assertEquals(GREEN, pixels()[300, 212])
        press(Key.B)
        assertShows(CompareShow.AFTER)
        tap()
        press(Key.B)
        press(Key.Spacebar)
        assertShows(CompareShow.BEFORE)
    }

    @Test
    fun `a tap on one of two images shows it alone`() = runCompareTest {
        open(show = CompareShow.BOTH)
        tap(Offset(50f, 200f))
        assertShows(CompareShow.BEFORE)
        press(Key.B)
        tap(Offset(350f, 200f))
        assertShows(CompareShow.AFTER)
    }

    @Test
    fun `wide images are stacked`() = runCompareTest {
        val wide = comparison("b", compared("b-old", width = 800, height = 300), compared("b-new", 800, 300))
        open(listOf(wide), show = CompareShow.BOTH)
        awaitColor(RED, y = 114)
        assertEquals(GREEN, pixels()[200, 310])
        tap(Offset(200f, 300f))
        assertShows(CompareShow.AFTER)
    }

    @Test
    fun `an added image is all there is`() = runCompareTest {
        open(listOf(comparison("b", before = null, areas = emptyList())), show = CompareShow.BEFORE)
        awaitColor(GREEN)
        assertShows(CompareShow.AFTER)
        tap()
        press(Key.Spacebar)
        press(Key.B)
        press(Key.H)
        press(Key.Z)
        assertShows(CompareShow.AFTER)
        assertEquals(CompareShow.BEFORE, state.show, "the choice stays for the next comparison")
        assertFalse(state.isHighlightOn)
        assertEquals(emptyList(), actions)
        listOf("Before", "Both").forEach { ui.onNodeWithText(it).assertIsNotEnabled() }
        listOf("Highlight", "Zoom").forEach {
            ui.onNodeWithContentDescription(it).assertIsNotEnabled()
        }
    }

    @Test
    fun `a removed image is shown though the choice is the new one`() = runCompareTest {
        open(listOf(comparison("b", after = null, areas = emptyList()), comparison("c")))
        awaitColor(RED)
        assertShows(CompareShow.BEFORE)
        assertTrue(state.isImageShown)
        press(Key.DirectionRight)
        assertShows(CompareShow.AFTER)
        assertEquals(emptyList(), shows())
    }

    @Test
    fun `both keep the same corner when their sizes differ`() = runCompareTest {
        val item = comparison("b", compared("b-old", width = 192, height = 376), compared("b-new", 384, 188))
        open(listOf(item))
        awaitColor(GREEN, x = 100, y = 100)
        assertAt(1f, Offset(8f, 8f))
        assertEquals(GREEN, pixels()[380, 100])
        assertEquals(item.colorScheme.surfaceContainerHighest, pixels()[100, 300])
        press(Key.Spacebar)
        assertAt(1f, Offset(8f, 8f))
        assertEquals(RED, pixels()[100, 300])
        assertEquals(item.colorScheme.surfaceContainerHighest, pixels()[380, 100])
    }

    @Test
    fun `the controls choose too`() = runCompareTest {
        open()
        ui.onNodeWithText("Before").assertIsEnabled().performClick()
        assertShows(CompareShow.BEFORE)
        ui.onNodeWithText("Both").performClick()
        // The name above the image says so too.
        val after = ui.onNode(hasText("After").and(hasClickAction()))
        after.performClick()
        after.performClick()
        assertEquals(listOf(CompareShow.BEFORE, CompareShow.BOTH, CompareShow.AFTER), shows())
    }
}
