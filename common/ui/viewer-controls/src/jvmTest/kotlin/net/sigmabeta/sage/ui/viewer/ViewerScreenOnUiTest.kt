@file:OptIn(ExperimentalTestApi::class)

package net.sigmabeta.sage.ui.viewer

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import net.sigmabeta.sage.appcomm.SageEvent
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

/** Reading by hand keeps the screen on, over each kind of strip, with the real ten-minute lock. */
class ViewerScreenOnUiTest {
    /** Swipes [fraction] of the width towards the next Page, slowly enough not to fling. */
    private fun ComposeUiTest.swipeOn(fraction: Float) {
        onNodeWithTag(VIEWPORT).performTouchInput {
            val reach = Offset(width * fraction / 2, 0f)
            swipe(center + reach, center - reach, durationMillis = 1_000)
        }
        settle()
    }

    /** Lets nine of the ten minutes pass, does [read], and checks that it started the ten again. */
    private fun ComposeUiTest.assertKeepsScreenOn(viewer: TestViewer, kind: StripKind, read: () -> Unit) {
        viewer.pass(this, NINE_MINUTES)
        read()
        viewer.pass(this, NINE_MINUTES)
        assertTrue(viewer.isScreenKeptOn, "$kind: the screen may sleep nine minutes after the reader moved")
        viewer.pass(this, NINE_MINUTES)
        assertFalse(viewer.isScreenKeptOn, "$kind: the screen is kept on for ever")
    }

    @Test
    fun `a swipe to another page keeps the screen on`() = overEachStrip { kind ->
        val viewer = showViewer(size = PORTRAIT) { TestStrip(kind, it) }
        assertKeepsScreenOn(viewer, kind) { swipeOn(fraction = 0.8f) }
        assertEquals(1, viewer.focusedPage, "$kind")
    }

    @Test
    fun `a swipe takes the lock again once the warning shows`() = overEachStrip { kind ->
        val viewer = showViewer(size = PORTRAIT) { TestStrip(kind, it) }
        viewer.pass(this, 2 * NINE_MINUTES)
        assertIs<SageEvent.ShowSnackbar>(viewer.bus.sent.last(), "$kind")

        swipeOn(fraction = 0.8f)
        viewer.pass(this, 0)
        assertTrue(viewer.isScreenKeptOn, "$kind")
        // What an app takes the warning down on.
        assertEquals(SageEvent.ScreenOnTimerStarted, viewer.bus.sent.last(), "$kind")
    }

    @Test
    fun `scrolling freely within one page keeps the screen on`() = overEachStrip { kind ->
        val viewer = showViewer(size = PORTRAIT) { TestStrip(kind, it, scrollFreely = true) }
        assertKeepsScreenOn(viewer, kind) { swipeOn(fraction = 0.2f) }
        assertEquals(0, viewer.focusedPage, "$kind: the swipe was to stay within the page")
    }

    @Test
    fun `an accessibility service's scroll keeps the screen on`() = overEachStrip { kind ->
        val viewer = showViewer(size = PORTRAIT) { TestStrip(kind, it) }
        assertKeepsScreenOn(viewer, kind) {
            onNode(SemanticsMatcher.keyIsDefined(SemanticsActions.ScrollBy))
                .performSemanticsAction(SemanticsActions.ScrollBy) { scrollBy -> assertTrue(scrollBy(100f, 0f)) }
            settle()
        }
        assertEquals(1, viewer.focusedPage, "$kind")
    }

    private companion object {
        const val NINE_MINUTES = 9 * 60_000L
    }
}
