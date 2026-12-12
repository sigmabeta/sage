package net.sigmabeta.sage.ui.pagestrip

import androidx.compose.animation.core.SnapSpec
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.v2.runComposeUiTest
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The switch between pan bounds (the whole strip, or the focused document while zoomed in a narrow
 * viewport) happens after a gesture ends, and never makes what's drawn jump.
 */
@OptIn(ExperimentalTestApi::class)
class DocumentStripPanBoundsUiTest {
    private val three = listOf(document(1), document(2), document(3))

    /**
     * Zooms to 2 and pans to [offset] (zoomed strip pixels) while a finger is down, as a pinch would,
     * so the bounds stay the whole strip until it lifts.
     */
    private fun ComposeUiTest.pinchTo(strip: DocStrip, offset: Float) {
        strip.state.pointerDown = true
        zoomIn(strip, 2f)
        val now = strip.state.drawnScroll!!.second
        strip.scope.launch { strip.state.zoomableState.panBy(Offset(now - offset, 0f), SnapSpec()) }
        waitForIdle()
    }

    /** The left edge of document 1's last Page, in dp, each frame after the finger lifts. */
    private fun ComposeUiTest.liftAndSample(strip: DocStrip): List<Float> {
        mainClock.autoAdvance = false
        strip.state.pointerDown = false
        return List(FRAMES) {
            mainClock.advanceTimeByFrame()
            pageBounds(1L, 2).left.value
        }
    }

    @Test
    fun `a pinch ending across two documents eases back inside the focused one`() = runComposeUiTest {
        val strip = showDocumentStrip(three, initialKey = 1L, initialPage = 2)
        // Zoomed Pages are 600 wide, so document 1 ends at 1800; at 1650 the viewport shows the gap.
        pinchTo(strip, 1650f)
        val before = pageBounds(1L, 2).left.value

        val frames = listOf(before) + liftAndSample(strip)

        val steps = frames.zipWithNext { a, b -> abs(b - a) }
        val total = abs(frames.last() - before)
        assertEquals(OVERSHOOT_DP, total, 2f, "eased back to the document's end: $frames")
        assertTrue(steps.max() < total / 2, "no frame jumps most of the way: $frames")
        assertEquals(1L, strip.state.focused?.key)
    }

    @Test
    fun `a pinch ending inside the focused document does not move it`() = runComposeUiTest {
        val strip = showDocumentStrip(three, initialKey = 1L, initialPage = 2)
        pinchTo(strip, 1300f)
        val before = pageBounds(1L, 2).left.value

        val frames = liftAndSample(strip)

        assertTrue(frames.all { abs(it - before) < 0.5f }, "unchanged from $before: $frames")
    }

    private companion object {
        const val FRAMES = 20

        /** How far past document 1's end the pinch leaves the strip: 1650 - (1800 - 300). */
        const val OVERSHOOT_DP = 150f
    }
}
