@file:OptIn(ExperimentalTestApi::class)

package net.sigmabeta.sage.ui.viewer

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.click
import androidx.compose.ui.test.doubleClick
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.swipe
import net.sigmabeta.sage.appcomm.SageAction
import net.sigmabeta.sage.ui.pagestrip.TurnDirection
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** The controls over each kind of strip, with the real timing rules behind them. */
class ViewerStripControlsUiTest {
    private fun ComposeUiTest.tap(tag: String) {
        onNodeWithTag(tag).performTouchInput { click() }
        settle()
    }

    /** Taps the middle of the viewer, between the Turn buttons. */
    private fun ComposeUiTest.tapPage() = tap(VIEWPORT)

    private fun ComposeUiTest.press(key: Key) {
        onNodeWithTag(VIEWPORT).performKeyInput { pressKey(key) }
        settle()
    }

    /** The colour near the inner edge of the button that goes on, clear of its icon, over a grey Page. */
    private fun ComposeUiTest.buttonBackground(): Color {
        val pixels = onNodeWithTag(VIEWPORT).captureToImage().toPixelMap()
        return pixels[pixels.width * 3 / 4, pixels.height * 2 / 5]
    }

    @Test
    fun `the buttons Turn the strip and stop at its ends`() = overEachStrip { kind ->
        val viewer = showViewer { TestStrip(kind, it) }
        onNodeWithTag(TURN_PREVIOUS_TAG).assertIsNotEnabled()
        onNodeWithTag(TURN_NEXT_TAG).assertIsEnabled()

        repeat(PAGES - 1) { tap(TURN_NEXT_TAG) }
        assertEquals(PAGES - 1, viewer.focusedPage, "$kind")
        onNodeWithTag(TURN_PREVIOUS_TAG).assertIsEnabled()
        onNodeWithTag(TURN_NEXT_TAG).assertIsNotEnabled()

        tap(TURN_PREVIOUS_TAG)
        assertEquals(PAGES - 2, viewer.focusedPage, "$kind")
        assertEquals(
            List(PAGES - 1) { TurnDirection.FORWARD } + TurnDirection.BACKWARD,
            viewer.sent<ViewerAction.TurnButtonTapped>().map { it.direction },
        )
    }

    @Test
    fun `a held Turn key Turns again each time it repeats`() = overEachStrip { kind ->
        val viewer = showViewer { TestStrip(kind, it) }
        onNodeWithTag(VIEWPORT).performKeyInput {
            keyDown(Key.PageDown)
            // Long enough for one repeat.
            advanceEventTime(520)
            keyUp(Key.PageDown)
        }
        settle()
        assertEquals(
            List(2) { TurnDirection.FORWARD },
            viewer.sent<ViewerAction.TurnKeyPressed>().map { it.direction },
        )
        assertEquals(2, viewer.focusedPage, "$kind")
    }

    @Test
    fun `every key a pedal sends Turns`() = overEachStrip { kind ->
        val viewer = showViewer { TestStrip(kind, it) }
        val pages = listOf(Key.PageDown, Key.DirectionRight, Key.PageUp, Key.DirectionLeft).map { key ->
            press(key)
            viewer.focusedPage
        }
        assertEquals(listOf(1, 2, 1, 0), pages, "$kind")
        assertEquals(
            listOf(TurnDirection.FORWARD, TurnDirection.FORWARD, TurnDirection.BACKWARD, TurnDirection.BACKWARD),
            viewer.sent<ViewerAction.TurnKeyPressed>().map { it.direction },
        )
    }

    @Test
    fun `two quick taps on a button Turn twice and neither zoom nor tap the page`() = overEachStrip { kind ->
        val viewer = showViewer { TestStrip(kind, it) }
        onNodeWithTag(TURN_NEXT_TAG).performTouchInput { doubleClick() }
        settle()
        assertEquals(2, viewer.focusedPage, "$kind")
        assertFalse(viewer.controls.state.value.isZoomed)
        assertTrue(viewer.sent<ViewerAction.ScreenTapped>().isEmpty())
    }

    @Test
    fun `a drag that starts on a button moves the strip`() = overEachStrip { kind ->
        val viewer = showViewer(size = PORTRAIT, initialPage = 1) { TestStrip(kind, it, initialPage = 1) }
        onNodeWithTag(TURN_PREVIOUS_TAG).performTouchInput {
            swipe(center, center + Offset(width * 2f, 0f), durationMillis = 300)
        }
        settle()
        assertEquals(0, viewer.focusedPage, "$kind")
        assertTrue(viewer.sent<ViewerAction.TurnButtonTapped>().isEmpty())
    }

    @Test
    fun `the buttons fade after the bars, a Turn shows them and a faded button still Turns`() = overEachStrip { kind ->
        val viewer = showViewer(initialPage = 1) { TestStrip(kind, it, initialPage = 1) }
        val shown = buttonBackground()
        viewer.pass(this, 1_501)
        assertFalse(viewer.bars.visible.value)
        viewer.pass(this, 1_001)
        val faded = buttonBackground()
        assertTrue(shown.red < faded.red, "$kind: the button did not fade: $shown then $faded")

        tap(TURN_NEXT_TAG)
        assertEquals(2, viewer.focusedPage, "$kind")
        assertTrue(viewer.controls.state.value.buttonsVisible)
        assertFalse(viewer.bars.visible.value, "a Turn showed the bars")
        viewer.pass(this, 1_001)
        assertFalse(viewer.controls.state.value.buttonsVisible)
    }

    @Test
    fun `a pedal's keys Turn the strip and show the buttons`() = overEachStrip { kind ->
        val viewer = showViewer { TestStrip(kind, it) }
        viewer.pass(this, 5_000)
        viewer.pass(this, 5_000)
        assertFalse(viewer.controls.state.value.buttonsVisible)

        press(Key.PageDown)
        assertTrue(viewer.controls.state.value.buttonsVisible)
        press(Key.DirectionRight)
        assertEquals(2, viewer.focusedPage, "$kind")
        press(Key.PageUp)
        press(Key.DirectionLeft)
        assertEquals(0, viewer.focusedPage, "$kind")
        val forward = TurnDirection.FORWARD
        val backward = TurnDirection.BACKWARD
        assertEquals(
            listOf(forward, forward, backward, backward),
            viewer.sent<ViewerAction.TurnKeyPressed>().map { it.direction },
        )
    }

    @Test
    fun `a tap on the page brings the bars and the buttons back`() = overEachStrip { kind ->
        val viewer = showViewer { TestStrip(kind, it) }
        viewer.pass(this, 1_501)
        viewer.pass(this, 1_001)
        assertFalse(viewer.bars.visible.value)

        tapPage()
        assertTrue(viewer.bars.visible.value, "$kind")
        assertTrue(viewer.controls.state.value.buttonsVisible)
        viewer.pass(this, 1_501)
        assertFalse(viewer.bars.visible.value)
    }

    @Test
    fun `zooming takes the buttons away until a key resets the zoom`() = overEachStrip { kind ->
        val viewer = showViewer(initialPage = 1) { TestStrip(kind, it, initialPage = 1) }
        onNodeWithTag(VIEWPORT).performTouchInput { doubleClick() }
        settle()
        assertTrue(viewer.controls.state.value.isZoomed, "$kind")
        onAllNodesWithTag(TURN_NEXT_TAG).assertCountEquals(0)
        onAllNodesWithTag(TURN_PREVIOUS_TAG).assertCountEquals(0)

        press(Key.DirectionRight)
        assertFalse(viewer.controls.state.value.isZoomed)
        assertEquals(1, viewer.focusedPage, "$kind: the key Turned as well")
        onNodeWithTag(TURN_NEXT_TAG).assertExists()
        assertTrue(viewer.controls.state.value.buttonsVisible)
    }

    /** How far a slow swipe over a fifth of the width leaves the strip from where it was, in portrait. */
    private fun ComposeUiTest.movedByAShortSwipe(kind: StripKind, scrollFreely: Boolean): Float {
        showViewer(size = PORTRAIT) { TestStrip(kind, it, scrollFreely = scrollFreely) }
        val page = onNodeWithContentDescription("page 1")
        val start = page.fetchSemanticsNode().positionInRoot.x
        onNodeWithTag(VIEWPORT).performTouchInput {
            swipe(center, center - Offset(width / 5f, 0f), durationMillis = 1_000)
        }
        settle()
        return start - page.fetchSemanticsNode().positionInRoot.x
    }

    @Test
    fun `portrait goes a page per swipe`() = overEachStrip { kind ->
        assertEquals(0f, movedByAShortSwipe(kind, scrollFreely = false), absoluteTolerance = 1f, "$kind")
    }

    @Test
    fun `portrait scrolls freely when the app's setting says so`() = overEachStrip { kind ->
        assertTrue(movedByAShortSwipe(kind, scrollFreely = true) > 1f, "$kind")
    }

    @Test
    fun `Escape asks to leave the viewer`() = overEachStrip { kind ->
        val viewer = showViewer { TestStrip(kind, it) }
        press(Key.Escape)
        assertEquals(1, viewer.actions.count { it == SageAction.DeviceBack }, "$kind")
    }

    @Test
    fun `the buttons carry the app's tags and descriptions`() = overEachStrip { kind ->
        showViewer(initialPage = 1) {
            TestStrip(kind, it, initialPage = 1, turnButtons = TurnButtonOptions("back", "on", "Zurück", "Weiter"))
        }
        onNodeWithTag("back").assertHasClickAction()
        onNodeWithTag("on").assertHasClickAction()
        onNodeWithContentDescription("Zurück").assertIsEnabled()
        onNodeWithContentDescription("Weiter").assertIsEnabled()
    }
}
