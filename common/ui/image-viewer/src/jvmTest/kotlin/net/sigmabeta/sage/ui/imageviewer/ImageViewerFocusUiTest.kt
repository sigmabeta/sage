@file:OptIn(ExperimentalTestApi::class)

package net.sigmabeta.sage.ui.imageviewer

import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
import kotlin.test.Test
import kotlin.test.assertEquals

/** The keyboard focus when the control that has it goes, in the middle of a list so that no button is disabled. */
class ImageViewerFocusUiTest {
    private val five = listOf(
        item("d"),
        item("a"),
        item("b", width = 1_000, height = 500, startScale = 0.4f),
        item("c"),
        item("e"),
    )

    private fun ViewerScene.awaitFailure() = ui.waitUntil(timeoutMillis = 5_000) {
        ui.onAllNodesWithText("Kaputt").fetchSemanticsNodes().isNotEmpty()
    }

    /** The image has the focus, and its keys work. */
    private fun ViewerScene.assertKeysWork() {
        stage.assertIsFocused()
        val before = state.currentIndex
        press(Key.DirectionLeft)
        assertEquals(before - 1, state.currentIndex)
    }

    @Test
    fun `it returns to the image when the next one has no scale to switch`() = runViewerTest {
        open(five, barsVisible = true)
        ui.onNodeWithText("Real size").requestFocus()
        press(Key.DirectionRight)
        assertCurrent("c")
        assertKeysWork()
    }

    @Test
    fun `it returns to the image when Retry was pressed`() = runViewerTest {
        images.failing += "b"
        open(five)
        awaitFailure()
        images.pending += "b"
        ui.onNodeWithText("Nochmal").requestFocus()
        ui.onNodeWithText("Nochmal").performClick()
        settle()
        assertKeysWork()
    }

    @Test
    fun `it returns to the image when the page with Retry is left`() = runViewerTest {
        images.failing += "b"
        open(five)
        awaitFailure()
        ui.onNodeWithText("Nochmal").requestFocus()
        press(Key.DirectionRight)
        assertCurrent("c")
        assertKeysWork()
    }

    @Test
    fun `it stays on a control that is still there`() = runViewerTest {
        open(five, barsVisible = true)
        ui.onNodeWithContentDescription("Next").requestFocus()
        press(Key.DirectionRight)
        assertCurrent("c")
        ui.onNodeWithContentDescription("Next").assertIsFocused()
        press(Key.DirectionLeft)
        ui.onNodeWithText("Real size").requestFocus()
        press(Key.Enter)
        ui.onNodeWithText("Fit").assertIsFocused()
    }

    @Test
    fun `it returns to the image when a control of the app's own goes`() = runViewerTest {
        var hasButton by mutableStateOf(true)
        topBarActions = { if (hasButton) TextButton(onClick = {}) { Text("Own") } }
        open(five, barsVisible = true)
        ui.onNodeWithText("Own").requestFocus()
        ui.runOnIdle { hasButton = false }
        settle()
        assertKeysWork()
    }

    @Test
    fun `it isn't taken from a menu of the app's own`() = runViewerTest {
        topBarActions = {
            Popup(properties = PopupProperties(focusable = true)) {
                TextButton(onClick = {}, modifier = Modifier.size(100.dp)) { Text("In the menu") }
            }
        }
        open(five, barsVisible = true)
        ui.onNodeWithText("In the menu").requestFocus()
        settle()
        ui.onNodeWithText("In the menu").assertIsFocused()
    }
}
