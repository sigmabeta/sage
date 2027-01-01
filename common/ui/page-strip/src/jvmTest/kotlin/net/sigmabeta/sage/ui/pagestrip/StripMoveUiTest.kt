@file:OptIn(ExperimentalTestApi::class)

package net.sigmabeta.sage.ui.pagestrip

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.click
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.test.v2.runComposeUiTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** What a strip reports as the reader moving it, and what it doesn't. */
class StripMoveUiTest {
    private val three = listOf(document(1), document(2), document(3))

    @Test
    fun `opening on a later page and a tap are not moves`() = runComposeUiTest {
        val strip = showDocumentStrip(three, initialKey = 2L, initialPage = DocumentStripState.LAST_PAGE)
        onNodeWithTag(VIEWPORT).performTouchInput { click() }
        mainClock.advanceTimeBy(1_000)
        waitForIdle()

        assertEquals(StripFocus(2L, 2), strip.state.focused)
        assertEquals(0, strip.moves)
    }

    @Test
    fun `the focused document going away is not a move`() = runComposeUiTest {
        val strip = showDocumentStrip(three, initialKey = 2L, initialPage = 1)
        strip.documents = listOf(document(1), document(3))
        waitForIdle()

        assertEquals(StripFocus(3L, 0), strip.state.focused)
        assertEquals(0, strip.moves)
    }

    @Test
    fun `panning a zoomed page up and down is a move`() = runComposeUiTest {
        val strip = showDocumentStrip(three, initialKey = 2L, initialPage = 1)
        zoomIn(strip, factor = 3f)
        val focused = strip.state.focused
        val before = strip.moves
        onNodeWithTag(VIEWPORT).performTouchInput {
            swipe(center, center - Offset(0f, height / 4f), durationMillis = 1_000)
        }
        waitForIdle()

        assertEquals(focused, strip.state.focused)
        assertTrue(strip.moves > before)
    }
}
