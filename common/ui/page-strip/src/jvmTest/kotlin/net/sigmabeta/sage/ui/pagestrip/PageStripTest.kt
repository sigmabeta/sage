package net.sigmabeta.sage.ui.pagestrip

import androidx.compose.animation.core.SnapSpec
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.click
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * The page strip over a flat-colour fake document of five portrait Pages, in a landscape viewport
 * where one Page fits fully at a time: opening, Turns, zoom, taps and the scroll semantics.
 */
@OptIn(ExperimentalTestApi::class)
class PageStripTest {
    @Test
    fun `opening on a page focuses it and shows it whole`() = runComposeUiTest {
        // Not the middle Page, which a centred strip would show without any placement.
        val strip = showStrip(initialPage = 3)

        assertEquals(3, strip.state.focusedPage)
        assertTrue(isFullyVisible(3), "page 4 is fully visible")
        assertFalse(isFullyVisible(2), "page 3 is not")
        assertFalse(isFullyVisible(4), "page 5 is not")
    }

    @Test
    fun `right and page down turn forward and report the new focus`() = runComposeUiTest {
        val strip = showStrip(initialPage = 1)

        press(Key.DirectionRight)

        assertEquals(2, strip.state.focusedPage)
        assertTrue(isFullyVisible(2), "page 3 is fully visible")

        press(Key.PageDown)

        assertEquals(3, strip.state.focusedPage)
        assertTrue(isFullyVisible(3), "page 4 is fully visible")
        assertEquals(listOf(2, 3), strip.focusChanges.toList())
    }

    @Test
    fun `left and page up turn backward`() = runComposeUiTest {
        val strip = showStrip(initialPage = 3)

        press(Key.DirectionLeft)
        press(Key.PageUp)

        assertEquals(1, strip.state.focusedPage)
        assertTrue(isFullyVisible(1), "page 2 is fully visible")
        assertEquals(listOf(2, 1), strip.focusChanges.toList())
    }

    @Test
    fun `there is no turning back from the first page`() = runComposeUiTest {
        val strip = showStrip(initialPage = 0)

        assertFalse(strip.state.canTurnBackward)
        assertTrue(strip.state.canTurnForward)
    }

    @Test
    fun `there is no turning forward from the last page`() = runComposeUiTest {
        val strip = showStrip(initialPage = 4)

        assertTrue(strip.state.canTurnBackward)
        assertFalse(strip.state.canTurnForward)
    }

    @Test
    fun `turning forward onto the last page ends the forward turns`() = runComposeUiTest {
        val strip = showStrip(initialPage = 3)

        press(Key.DirectionRight)

        assertEquals(4, strip.state.focusedPage)
        assertFalse(strip.state.canTurnForward)
    }

    @Test
    fun `nothing can turn before the document loads`() = runComposeUiTest {
        lateinit var state: PageStripState
        setTestContent {
            state = rememberPageStripState(initialPage = 2, onFocusedPageChange = {})
            PageStrip(state, decoder = null, onTap = {}, modifier = Modifier.size(400.dp, 300.dp))
        }
        waitForIdle()

        assertFalse(state.canTurnForward)
        assertFalse(state.canTurnBackward)
    }

    @Test
    fun `a key while zoomed resets the zoom and does not turn`() = runComposeUiTest {
        val strip = showStrip(initialPage = 2)
        zoomIn(strip, 2f)
        assertTrue(strip.state.isZoomed)
        val focusedWhileZoomed = strip.state.focusedPage

        press(Key.DirectionRight)

        assertFalse(strip.state.isZoomed)
        assertEquals(focusedWhileZoomed, strip.state.focusedPage)
    }

    @Test
    fun `a key while zoomed shows the page that was under the centre whole`() = runComposeUiTest {
        val strip = showStrip(initialPage = 0)
        val pageWidth = onNodeWithContentDescription("page 1").fetchSemanticsNode().size.width.toFloat()
        val viewportWidth = onNodeWithTag(VIEWPORT).fetchSemanticsNode().size.width.toFloat()
        zoomIn(strip, 2f)
        // Pan so the viewport's centre is just inside Page 3's left edge, at zoom 2.
        val wanted = (2.1f * pageWidth) * 2f - viewportWidth / 2f
        strip.scope.launch {
            strip.state.zoomableState.panBy(Offset(strip.state.scrollOffset - wanted, 0f), SnapSpec())
        }
        waitForIdle()
        assertEquals(2, strip.state.focusedPage, "page 3 is under the centre")
        strip.focusChanges.clear()

        press(Key.DirectionRight)

        assertFalse(strip.state.isZoomed)
        assertEquals(2, strip.state.focusedPage)
        assertTrue(isFullyVisible(2), "page 3 is fully visible")
        assertEquals(emptyList(), strip.focusChanges.toList(), "no Turn happened")
    }

    /** Scrolls the mouse wheel up (towards zooming in) over the strip while [modifier] is held. */
    private fun ComposeUiTest.scrollWheelWith(modifier: Key?) {
        val viewport = onNodeWithTag(VIEWPORT)
        if (modifier != null) viewport.performKeyInput { keyDown(modifier) }
        viewport.performMouseInput {
            moveTo(center)
            repeat(WHEEL_NOTCHES) { scroll(-1f) }
        }
        if (modifier != null) viewport.performKeyInput { keyUp(modifier) }
        mainClock.advanceTimeBy(TURN_SETTLE_MS)
        waitForIdle()
    }

    @Test
    fun `alt and the wheel zoom in`() = runComposeUiTest {
        val strip = showStrip(initialPage = 2)

        scrollWheelWith(Key.AltLeft)

        assertTrue(strip.state.isZoomed)
    }

    @Test
    fun `ctrl and the wheel zoom in`() = runComposeUiTest {
        val strip = showStrip(initialPage = 2)

        scrollWheelWith(Key.CtrlLeft)

        assertTrue(strip.state.isZoomed)
    }

    @Test
    fun `cmd and the wheel zoom in`() = runComposeUiTest {
        val strip = showStrip(initialPage = 2)

        scrollWheelWith(Key.MetaLeft)

        assertTrue(strip.state.isZoomed)
    }

    @Test
    fun `the wheel alone does not zoom`() = runComposeUiTest {
        val strip = showStrip(initialPage = 2)

        scrollWheelWith(modifier = null)

        assertFalse(strip.state.isZoomed)
    }

    @Test
    fun `zooming in asks the decoder for finer tiles`() = runComposeUiTest {
        val strip = showStrip(initialPage = 2)
        val coarsest = strip.decoder.requests.minOf { it.sampleSize }

        zoomIn(strip, DEFAULT_MAX_ZOOM)

        val finer = strip.decoder.requests.filter { it.sampleSize < coarsest }
        assertTrue(finer.isNotEmpty(), "asked for a sample size below $coarsest: ${strip.decoder.requests}")
    }

    @Test
    fun `swiping to the next page focuses it and reports it`() = runComposeUiTest {
        val strip = showStrip(initialPage = 1)

        // Drag left by about a Page, slowly enough not to fling far.
        onNodeWithTag(VIEWPORT).performTouchInput {
            swipeLeft(startX = centerX + px(120.dp), endX = centerX - px(120.dp), durationMillis = 1000)
        }
        mainClock.advanceTimeBy(TAP_SETTLE_MS)
        waitForIdle()

        assertEquals(2, strip.state.focusedPage)
        assertEquals(listOf(2), strip.focusChanges.toList())
    }

    @Test
    fun `a tap reaches the caller`() = runComposeUiTest {
        val strip = showStrip(initialPage = 2)

        onNodeWithTag(VIEWPORT).performTouchInput { click() }
        mainClock.advanceTimeBy(TAP_SETTLE_MS)
        waitForIdle()

        assertEquals(1, strip.taps)
    }

    @Test
    fun `the strip is announced as a horizontal scroller that can scroll both ways`() = runComposeUiTest {
        showStrip(initialPage = 2)

        val range = scroller().fetchSemanticsNode().config[SemanticsProperties.HorizontalScrollAxisRange]

        assertTrue(range.value() > 0f, "scrolled away from the start: ${range.value()}")
        assertTrue(range.value() < range.maxValue(), "short of the end: ${range.value()} of ${range.maxValue()}")
    }

    @Test
    fun `a semantic scroll pans the strip and moves the focus`() = runComposeUiTest {
        val strip = showStrip(initialPage = 1)
        val pageWidth = onNodeWithContentDescription("page 2").fetchSemanticsNode().size.width.toFloat()

        scroller().performSemanticsAction(SemanticsActions.ScrollBy) { scrollBy ->
            assertTrue(scrollBy(pageWidth, 0f), "the strip takes the scroll")
        }
        waitForIdle()

        assertEquals(2, strip.state.focusedPage)
        assertTrue(isFullyVisible(2), "page 3 is fully visible")
    }

    @Test
    fun `a turn animates for about a quarter of a second`() = runComposeUiTest {
        showStrip(initialPage = 1)
        mainClock.autoAdvance = false

        onNodeWithTag(VIEWPORT).performKeyInput { pressKey(Key.DirectionRight) }
        mainClock.advanceTimeBy(HALF_TURN_MS)

        assertTrue(distanceFromCentre(2) > 10.dp, "page 3 is still on its way to the centre")

        mainClock.advanceTimeBy(TURN_SETTLE_MS)

        assertTrue(distanceFromCentre(2) < 1.dp, "page 3 has landed in the centre")
    }

    @Test
    fun `two quick turns move two pages`() = runComposeUiTest {
        // Portrait: narrow, so each Turn moves exactly one Page.
        val strip = showStrip(
            initialPage = 0,
            decoder = FlatColourDecoder(pageCount = 4),
            width = 300.dp,
            height = 500.dp,
        )
        mainClock.autoAdvance = false

        onNodeWithTag(VIEWPORT).performKeyInput { pressKey(Key.DirectionRight) }
        mainClock.advanceTimeBy(QUICK_REPEAT_MS)
        onNodeWithTag(VIEWPORT).performKeyInput { pressKey(Key.DirectionRight) }
        mainClock.advanceTimeBy(TURN_SETTLE_MS * 2)
        waitForIdle()

        assertEquals(2, strip.state.focusedPage)
        assertTrue(isFullyVisible(2), "page 3 is fully visible")
        assertTrue(distanceFromCentre(2) < 1.dp, "page 3 has landed in the centre")
    }
}
