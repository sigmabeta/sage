@file:OptIn(ExperimentalTestApi::class)

package net.sigmabeta.sage.ui.imageviewer

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.click
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.requestFocus
import net.sigmabeta.sage.appcomm.SageAction
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** The bars, fullscreen, closing, the keyboard focus and what a screen reader is told. */
class ImageViewerBarsUiTest {
    @Test
    fun `a tap shows the bars, which stay until the next one`() = runViewerTest {
        open()
        ui.onNodeWithTag(IMAGE_VIEWER_PANEL_TAG).assertDoesNotExist()

        touch { click(Offset(200f, 300f)) }
        ui.mainClock.advanceTimeBy(30_000)
        ui.onNodeWithTag(IMAGE_VIEWER_TOP_BAR_TAG).assertIsDisplayed()
        ui.onNodeWithTag(IMAGE_VIEWER_PANEL_TAG).assertIsDisplayed()
        ui.onNodeWithText("Title b").assertIsDisplayed()
        ui.onNodeWithText("Text b").assertIsDisplayed()
        assertEquals(Offset.Zero, offset, "the image must not move for the bars")

        touch { click(Offset(200f, 300f)) }
        ui.onNodeWithTag(IMAGE_VIEWER_TOP_BAR_TAG).assertDoesNotExist()
        ui.onNodeWithTag(IMAGE_VIEWER_PANEL_TAG).assertDoesNotExist()
        assertEquals(listOf(true, false), sent<ImageViewerAction.BarsToggled>().map { it.isVisible })
    }

    @Test
    fun `a tap on a bar is the bar's`() = runViewerTest {
        open(barsVisible = true)
        ui.onNodeWithText("Heading").performClick()
        ui.onNodeWithText("Title b").performClick()
        settle()
        assertTrue(state.barsVisible)
    }

    @Test
    fun `a click of the mouse toggles too, and so does enter`() = runViewerTest {
        open()
        stage.performMouseInput { click(center) }
        settle()
        assertTrue(state.barsVisible)
        press(Key.Enter)
        assertFalse(state.barsVisible)
    }

    @Test
    fun `enter on a focused control is the control's, and the focus returns when the bars go`() = runViewerTest {
        open(barsVisible = true)
        stage.assertIsFocused()
        ui.onNodeWithContentDescription("Previous").requestFocus()
        press(Key.DirectionRight)
        assertCurrent("c")

        ui.onNodeWithContentDescription("Previous").requestFocus()
        ui.runOnIdle { state.toggleBars() }
        settle()
        stage.assertIsFocused()
    }

    @Test
    fun `the focus returns to the image when its button is disabled`() = runViewerTest {
        open(barsVisible = true)
        ui.onNodeWithContentDescription("Next").requestFocus()
        ui.runOnIdle { state.goForward() }
        settle()
        assertCurrent("c")
        stage.assertIsFocused()
    }

    @Test
    fun `holding escape closes once, and nothing of it reaches the screen below`() = runViewerTest {
        leavesOnBack = true
        open()
        ui.onRoot().performKeyInput { keyDown(Key.Escape) }
        settle()
        ui.onRoot().performKeyInput { advanceEventTime(2_000) }
        settle()
        ui.onRoot().performKeyInput { keyUp(Key.Escape) }
        settle()
        assertEquals(1, sent<SageAction.DeviceBack>().size)
        assertFalse(isViewerShown)
        assertEquals(emptyList(), keysPassedOn)
    }

    @Test
    fun `each press of escape closes`() = runViewerTest {
        open()
        press(Key.Escape)
        press(Key.Escape)
        assertEquals(2, sent<SageAction.DeviceBack>().size)
    }

    @Test
    fun `back in the bar and the escape key close, leaving fullscreen first`() = runViewerTest {
        open(barsVisible = true)
        touch { click(Offset(200f, 300f)) }
        assertEquals(listOf("request"), host.calls)

        press(Key.Escape)
        assertEquals(1, sent<SageAction.DeviceBack>().size)
        assertEquals(listOf("request", "exit"), host.calls)

        ui.runOnIdle { state.toggleBars() }
        settle()
        ui.onNodeWithContentDescription("Back").performClick()
        assertEquals(2, sent<SageAction.DeviceBack>().size)
    }

    @Test
    fun `opened with the bars shown, only the tap that hides them goes fullscreen`() = runViewerTest {
        open(barsVisible = true)
        assertEquals(emptyList(), host.calls)
        touch { click(Offset(200f, 300f)) }
        assertEquals(listOf("request"), host.calls)
        touch { click(Offset(200f, 300f)) }
        touch { click(Offset(200f, 300f)) }
        assertEquals(listOf("request"), host.calls, "it is fullscreen already")
    }

    @Test
    fun `leaving fullscreen by the browser's means is back, and closing the viewer leaves it`() = runViewerTest {
        open()
        assertEquals(listOf("request"), host.calls)
        ui.runOnIdle { host.leave() }
        assertEquals(1, sent<SageAction.DeviceBack>().size)

        touch { click(Offset(200f, 300f)) }
        touch { click(Offset(200f, 300f)) }
        close()
        assertEquals(listOf("request", "request", "exit"), host.calls)
        assertEquals(1, sent<SageAction.DeviceBack>().size)
    }

    @Test
    fun `the image says what it is and what can be done`() = runViewerTest {
        open(listOf(item("a"), item("b", height = 1_000)))
        val config = stage.assertContentDescriptionEquals("Image b").fetchSemanticsNode().config
        assertEquals("Caption b", config[SemanticsProperties.StateDescription])
        assertEquals(Role.Image, config[SemanticsProperties.Role])
        assertEquals("Show", config[SemanticsActions.OnClick].label)
        assertEquals(listOf("Previous", "Show"), config[SemanticsActions.CustomActions].map { it.label })
        assertEquals(400f, config[SemanticsProperties.VerticalScrollAxisRange].maxValue())

        ui.runOnIdle { config[SemanticsActions.CustomActions].first().action() }
        settle()
        stage.assertContentDescriptionEquals("Image a")
        ui.onNodeWithContentDescription("Image b").assertDoesNotExist()

        stage.performSemanticsAction(SemanticsActions.OnClick)
        settle()
        assertTrue(state.barsVisible)
    }

    @Test
    fun `a note about the scale shows for two seconds when an image opens`() = runViewerTest {
        open(listOf(item("b"), item("a", startScale = 0.5f, note = "50%")))
        ui.onNodeWithText("50%").assertDoesNotExist()
        ui.runOnIdle { state.goForward() }
        ui.mainClock.advanceTimeBy(1_500)
        ui.onNodeWithText("50%").assertIsDisplayed()
        ui.mainClock.advanceTimeBy(1_500)
        ui.onNodeWithText("50%").assertDoesNotExist()
    }
}
