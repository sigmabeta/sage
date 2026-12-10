package net.sigmabeta.sage.ui.pagestrip

import androidx.compose.animation.core.SnapSpec
import androidx.compose.foundation.layout.size
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.click
import androidx.compose.ui.test.doubleClick
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.swipe
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * The page strip paging in a narrow viewport (see [pageAfterDrag]), and still scrolling freely where
 * paging doesn't apply.
 */
@OptIn(ExperimentalTestApi::class)
class PageStripPagingUiTest {
    @Test
    fun `paging, a short slow drag springs back`() = runComposeUiTest {
        val strip = showNarrowStrip(initialPage = 2)

        drag(startX = 40.dp, endX = -40.dp, durationMillis = SLOW_DRAG_MS)

        assertEquals(2, strip.state.focusedPage)
        assertTrue(distanceFromCentre(2) < 1.dp, "page 3 is back in place")
        assertEquals(emptyList(), strip.focusChanges.toList())
    }

    @Test
    fun `paging, a slow drag past half a page lands on the next page`() = runComposeUiTest {
        val strip = showNarrowStrip(initialPage = 2)

        drag(startX = 100.dp, endX = -100.dp, durationMillis = SLOW_DRAG_MS)

        assertEquals(3, strip.state.focusedPage)
        assertTrue(distanceFromCentre(3) < 1.dp, "page 4 is in place")
        assertEquals(listOf(3), strip.focusChanges.toList())
    }

    @Test
    fun `paging, a slow drag back past half a page lands on the previous page`() = runComposeUiTest {
        val strip = showNarrowStrip(initialPage = 2)

        drag(startX = -100.dp, endX = 100.dp, durationMillis = SLOW_DRAG_MS)

        assertEquals(1, strip.state.focusedPage)
        assertTrue(distanceFromCentre(1) < 1.dp, "page 2 is in place")
    }

    @Test
    fun `paging, a short fast fling lands on the next page`() = runComposeUiTest {
        val strip = showNarrowStrip(initialPage = 2)

        drag(startX = 30.dp, endX = -30.dp, durationMillis = FLING_MS)

        assertEquals(3, strip.state.focusedPage)
        assertTrue(distanceFromCentre(3) < 1.dp, "page 4 is in place")
        assertEquals(listOf(3), strip.focusChanges.toList())
    }

    @Test
    fun `paging, a drag of more than a page lands on the next page only`() = runComposeUiTest {
        val strip = showNarrowStrip(initialPage = 1)

        // 700 pixels: more than two 300-wide Pages, well off the strip's left edge.
        drag(startX = 140.dp, endX = -560.dp, durationMillis = SLOW_DRAG_MS * 2)

        assertEquals(2, strip.state.focusedPage)
        assertTrue(distanceFromCentre(2) < 1.dp, "page 3 is in place")
        assertEquals(listOf(2), strip.focusChanges.toList())
    }

    @Test
    fun `paging, a drag at the last page stays put`() = runComposeUiTest {
        val strip = showNarrowStrip(initialPage = 4)

        drag(startX = 100.dp, endX = -100.dp, durationMillis = SLOW_DRAG_MS)

        assertEquals(4, strip.state.focusedPage)
        assertTrue(distanceFromCentre(4) < 1.dp, "page 5 is in place")
        assertEquals(emptyList(), strip.focusChanges.toList())
    }

    @Test
    fun `paging, a key at a release turns on from the settle's page`() = runComposeUiTest {
        val strip = showNarrowStrip(initialPage = 1)
        mainClock.autoAdvance = false
        onNodeWithTag(VIEWPORT).performTouchInput {
            down(Offset(centerX + px(100.dp), centerY))
            repeat(4) { moveBy(Offset(-px(50.dp), 0f), delayMillis = SLOW_MOVE_MS) }
        }
        // The Turn waits for the released position to reach telephoto, as the settle does.
        onNodeWithTag(VIEWPORT).performKeyInput { pressKey(Key.DirectionRight) }
        onNodeWithTag(VIEWPORT).performTouchInput { up() }
        mainClock.autoAdvance = true
        mainClock.advanceTimeBy(TAP_SETTLE_MS)
        waitForIdle()

        assertEquals(listOf(2, 3), strip.focusChanges.toList(), "each focus change is reported once")
        assertEquals(3, strip.state.focusedPage)
        assertTrue(distanceFromCentre(3) < 1.dp, "page 4 is in place")
    }

    @Test
    fun `paging, a new drag during a settle carries on from where the strip is`() = runComposeUiTest {
        val strip = showNarrowStrip(initialPage = 1)
        mainClock.autoAdvance = false
        onNodeWithTag(VIEWPORT).performTouchInput {
            swipe(Offset(centerX + px(100.dp), centerY), Offset(centerX - px(100.dp), centerY), SLOW_DRAG_MS)
        }
        mainClock.advanceTimeBy(HALF_TURN_MS)

        onNodeWithTag(VIEWPORT).performTouchInput { down(center) }
        val caught = announcedOffset()
        repeat(SETTLE_FRAMES) { mainClock.advanceTimeByFrame() }

        val pageWidth = onNodeWithContentDescription("page 1").fetchSemanticsNode().size.width
        assertTrue(caught > pageWidth + 1f && caught < 2 * pageWidth - 1f, "caught between Pages 2 and 3: $caught")
        assertEquals(caught, announcedOffset(), 1f, "the press holds the strip where it was")
        onNodeWithTag(VIEWPORT).performTouchInput {
            repeat(3) { moveBy(Offset(-px(80.dp), 0f)) }
            up()
        }
        mainClock.autoAdvance = true
        mainClock.advanceTimeBy(TAP_SETTLE_MS)
        waitForIdle()

        // Page 3 was focused as the first settle started. From where the press caught the strip,
        // the second drag passes half a Page beyond it, so it goes on to Page 4.
        assertEquals(3, strip.state.focusedPage)
        assertTrue(distanceFromCentre(3) < 1.dp, "page 4 is in place")
    }

    @Test
    fun `a wide viewport still scrolls freely`() = runComposeUiTest {
        showStrip(initialPage = 2)

        drag(startX = 40.dp, endX = -40.dp, durationMillis = SLOW_DRAG_MS)

        assertFalse(isOnAPage(), "the strip stays between Pages at ${announcedOffset()}")
    }

    @Test
    fun `zoomed in, a narrow strip still pans freely`() = runComposeUiTest {
        val strip = showNarrowStrip(initialPage = 2)
        zoomIn(strip, 2f)
        val before = announcedOffset()

        drag(startX = 40.dp, endX = -40.dp, durationMillis = SLOW_DRAG_MS)

        assertTrue(strip.state.isZoomed)
        assertTrue(announcedOffset() - before > px(20.dp), "panned from $before to ${announcedOffset()}")
    }

    @Test
    fun `with snapping off, a narrow strip scrolls freely`() = runComposeUiTest {
        showNarrowStrip(initialPage = 2, snapToPages = false)

        drag(startX = 40.dp, endX = -40.dp, durationMillis = SLOW_DRAG_MS)

        assertFalse(isOnAPage(), "the strip stays between Pages at ${announcedOffset()}")
    }

    @Test
    fun `paging, a tap still reaches the caller`() = runComposeUiTest {
        val strip = showNarrowStrip(initialPage = 2)

        onNodeWithTag(VIEWPORT).performTouchInput { click() }
        mainClock.advanceTimeBy(TAP_SETTLE_MS)
        waitForIdle()

        assertEquals(1, strip.taps)
    }

    @Test
    fun `paging, a double tap still zooms`() = runComposeUiTest {
        val strip = showNarrowStrip(initialPage = 2)

        onNodeWithTag(VIEWPORT).performTouchInput { doubleClick() }
        mainClock.advanceTimeBy(TAP_SETTLE_MS)
        waitForIdle()

        assertTrue(strip.state.isZoomed)
        assertEquals(0, strip.taps)
    }

    @Test
    fun `paging, a double tap that zooms out settles on the nearest page`() = runComposeUiTest {
        val strip = showNarrowStrip(initialPage = 2)
        val pageWidth = onNodeWithContentDescription("page 1").fetchSemanticsNode().size.width.toFloat()
        // A double tap at the deepest zoom zooms back out.
        zoomIn(strip, DEFAULT_MAX_ZOOM)
        // Centre the viewport just inside Page 4 (at 3.2 Pages).
        val wanted = 3.2f * pageWidth * DEFAULT_MAX_ZOOM - pageWidth / 2f
        // Read before launching: the coroutine runs on the UI thread, where a device's test rule
        // forbids synchronising calls such as reading semantics.
        val panBy = announcedOffset() - wanted
        strip.scope.launch { strip.state.zoomableState.panBy(Offset(panBy, 0f), SnapSpec()) }
        waitForIdle()

        onNodeWithTag(VIEWPORT).performTouchInput { doubleClick(center) }
        mainClock.advanceTimeBy(TAP_SETTLE_MS)
        waitForIdle()

        assertFalse(strip.state.isZoomed)
        assertTrue(isOnAPage(), "the strip settled on a Page, at ${announcedOffset()}")
        assertTrue(isFullyVisible(strip.state.focusedPage), "the Focused page is whole")
    }

    @Test
    fun `paging, a semantic scroll turns one page`() = runComposeUiTest {
        val strip = showNarrowStrip(initialPage = 1)

        scroller().performSemanticsAction(SemanticsActions.ScrollBy) { scrollBy ->
            assertTrue(scrollBy(10f, 0f), "the strip takes the scroll")
        }
        mainClock.advanceTimeBy(TURN_SETTLE_MS)
        waitForIdle()

        assertEquals(2, strip.state.focusedPage)
        assertTrue(distanceFromCentre(2) < 1.dp, "page 3 is in place")

        scroller().performSemanticsAction(SemanticsActions.ScrollBy) { scrollBy ->
            assertTrue(scrollBy(-10f, 0f), "the strip takes the scroll")
        }
        mainClock.advanceTimeBy(TURN_SETTLE_MS)
        waitForIdle()

        assertEquals(1, strip.state.focusedPage)
    }

    @Test
    fun `paging, a double tap during a settle zooms around the page under the tap`() = runComposeUiTest {
        val strip = showNarrowStrip(initialPage = 1)
        mainClock.autoAdvance = false
        onNodeWithTag(VIEWPORT).performTouchInput {
            swipe(Offset(centerX + px(100.dp), centerY), Offset(centerX - px(100.dp), centerY), SLOW_DRAG_MS)
        }
        mainClock.advanceTimeBy(DOUBLE_TAP_AFTER_SWIPE_MS)

        onNodeWithTag(VIEWPORT).performTouchInput { doubleClick() }
        mainClock.autoAdvance = true
        mainClock.advanceTimeBy(TAP_SETTLE_MS)
        waitForIdle()

        val zoom = strip.state.zoomableState.contentTransformation.scaleMetadata.userZoom
        assertEquals(DEFAULT_MAX_ZOOM, zoom, ZOOM_TOLERANCE, "the double tap zoomed all the way")
        assertTrue(isUnderCentre(strip.state.focusedPage), "page ${strip.state.focusedPage + 1} is under the tap")
    }

    @Test
    fun `paging, a swipe soon after a tap elsewhere is dragged`() = runComposeUiTest {
        val strip = showNarrowStrip(initialPage = 2)

        onNodeWithTag(VIEWPORT).performTouchInput { click() }
        mainClock.advanceTimeBy(SOON_AFTER_TAP_MS)
        onNodeWithTag(VIEWPORT).performTouchInput {
            val y = centerY + px(100.dp)
            swipe(Offset(centerX + px(100.dp), y), Offset(centerX - px(100.dp), y), QUICK_SWIPE_MS)
        }
        mainClock.advanceTimeBy(TAP_SETTLE_MS)
        waitForIdle()

        assertEquals(3, strip.state.focusedPage)
        assertFalse(strip.state.isZoomed)
    }

    @Test
    fun `leaving the screen mid-drag leaves nothing stuck`() = runComposeUiTest {
        val sized = SizedStrip(width = 300.dp, height = 500.dp)
        show(sized, initialPage = 1)
        val strip = sized.strip
        onNodeWithTag(VIEWPORT).performTouchInput {
            down(center)
            repeat(2) { moveBy(Offset(-px(40.dp), 0f)) }
        }
        waitForIdle()

        sized.shown = false
        waitForIdle()
        onNodeWithTag(VIEWPORT).performTouchInput { up() }
        sized.shown = true
        waitForIdle()
        press(Key.DirectionRight)

        assertEquals(2, strip.state.focusedPage)
        assertTrue(distanceFromCentre(2) < 1.dp, "page 3 is in place")
    }

    @Test
    fun `paging, a width change during a settle still lands on a page`() = runComposeUiTest {
        val sized = SizedStrip(width = 300.dp, height = 500.dp)
        show(sized, initialPage = 1)
        val strip = sized.strip
        mainClock.autoAdvance = false
        onNodeWithTag(VIEWPORT).performTouchInput {
            swipe(Offset(centerX + px(100.dp), centerY), Offset(centerX - px(100.dp), centerY), SLOW_DRAG_MS)
        }
        mainClock.advanceTimeBy(DOUBLE_TAP_AFTER_SWIPE_MS)

        repeat(RESIZE_FRAMES) {
            sized.width += 2.dp
            mainClock.advanceTimeByFrame()
        }
        mainClock.autoAdvance = true
        mainClock.advanceTimeBy(TAP_SETTLE_MS)
        waitForIdle()

        assertEquals(2, strip.state.focusedPage)
        assertTrue(distanceFromCentre(2) < 1.dp, "page 3 is in place")
    }
}
