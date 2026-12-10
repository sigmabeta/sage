package net.sigmabeta.sage.ui.pagestrip

import androidx.compose.animation.core.SnapSpec
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.click
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpRect
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * The page strip over a flat-colour fake document of five portrait Pages, in a landscape viewport
 * where one Page fits fully at a time.
 */
@OptIn(ExperimentalTestApi::class)
class PageStripTest {
    private class Strip(val decoder: FlatColourDecoder) {
        lateinit var state: PageStripState
        lateinit var scope: CoroutineScope
        val focusChanges = mutableStateListOf<Int>()
        var taps = 0
    }

    private fun ComposeUiTest.showStrip(
        initialPage: Int,
        decoder: FlatColourDecoder = FlatColourDecoder(),
        width: Dp = 400.dp,
        height: Dp = 300.dp,
    ): Strip {
        val strip = Strip(decoder)
        setContent {
            strip.state = rememberPageStripState(initialPage, onFocusedPageChange = { strip.focusChanges += it })
            strip.scope = rememberCoroutineScope()
            Box(Modifier.size(width, height).testTag(VIEWPORT)) {
                PageStrip(
                    state = strip.state,
                    decoder = strip.decoder,
                    onTap = { strip.taps++ },
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }
        waitForIdle()
        return strip
    }

    private fun ComposeUiTest.isFullyVisible(page: Int): Boolean {
        val viewport = onNodeWithTag(VIEWPORT).getUnclippedBoundsInRoot()
        val bounds = onNodeWithContentDescription("page ${page + 1}").getUnclippedBoundsInRoot()
        return bounds.within(viewport)
    }

    private fun DpRect.within(outer: DpRect): Boolean {
        val slack = 1.dp
        return left >= outer.left - slack && right <= outer.right + slack &&
            top >= outer.top - slack && bottom <= outer.bottom + slack
    }

    @Test
    fun `opening on a page focuses it and shows it whole`() = runComposeUiTest {
        // Not the middle Page, which a centred strip would show without any placement.
        val strip = showStrip(initialPage = 3)

        assertEquals(3, strip.state.focusedPage)
        assertTrue(isFullyVisible(3), "page 4 is fully visible")
        assertFalse(isFullyVisible(2), "page 3 is not")
        assertFalse(isFullyVisible(4), "page 5 is not")
    }

    private fun ComposeUiTest.press(key: Key) {
        onNodeWithTag(VIEWPORT).performKeyInput { pressKey(key) }
        mainClock.advanceTimeBy(TURN_SETTLE_MS)
        waitForIdle()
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
        setContent {
            state = rememberPageStripState(initialPage = 2, onFocusedPageChange = {})
            PageStrip(state, decoder = null, onTap = {}, modifier = Modifier.size(400.dp, 300.dp))
        }
        waitForIdle()

        assertFalse(state.canTurnForward)
        assertFalse(state.canTurnBackward)
    }

    private fun ComposeUiTest.zoomIn(strip: Strip, factor: Float) {
        strip.scope.launch { strip.state.zoomableState.zoomTo(factor, animationSpec = SnapSpec()) }
        waitForIdle()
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
            swipeLeft(startX = centerX + 120f, endX = centerX - 120f, durationMillis = 1000)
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

    private fun ComposeUiTest.scroller() =
        onNode(SemanticsMatcher.keyIsDefined(SemanticsProperties.HorizontalScrollAxisRange))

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

    /** How far [page]'s centre is from the viewport's centre, horizontally. */
    private fun ComposeUiTest.distanceFromCentre(page: Int): Dp {
        val viewport = onNodeWithTag(VIEWPORT).getUnclippedBoundsInRoot()
        val bounds = onNodeWithContentDescription("page ${page + 1}").getUnclippedBoundsInRoot()
        return abs(((bounds.left + bounds.right) - (viewport.left + viewport.right)).value / 2).dp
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
    fun `a resize keeps the focused page focused and whole`() = runComposeUiTest {
        val strip = Strip(FlatColourDecoder())
        var width by mutableStateOf(400.dp)
        setContent {
            strip.state = rememberPageStripState(initialPage = 3, onFocusedPageChange = { strip.focusChanges += it })
            Box(Modifier.size(width, 300.dp).testTag(VIEWPORT)) {
                PageStrip(strip.state, strip.decoder, onTap = {}, modifier = Modifier.fillMaxSize())
            }
        }
        waitForIdle()

        for (newWidth in listOf(700.dp, 250.dp, 1000.dp, 400.dp)) {
            width = newWidth
            waitForIdle()

            assertEquals(3, strip.state.focusedPage, "focus at width $newWidth")
            assertTrue(isFullyVisible(3), "page 4 is fully visible at width $newWidth")
        }
        assertEquals(emptyList(), strip.focusChanges.toList())
    }

    /** One frame of an animated resize: the viewport's size and the strip's offset, in pixels. */
    private data class ResizeFrame(val layout: PageStripLayout, val offset: Float, val canTurnForward: Boolean)

    /**
     * Shows five Pages at [width] x [heights].first() on [initialPage], optionally drags the strip by
     * [dragBy] pixels (to leave a position no Turn would land on), then steps the height through
     * [heights], one frame each, and records every frame.
     */
    private fun ComposeUiTest.animateResize(
        width: Dp,
        heights: List<Dp>,
        initialPage: Int,
        dragBy: Float,
    ): List<ResizeFrame> {
        val strip = Strip(FlatColourDecoder())
        var height by mutableStateOf(heights.first())
        setContent {
            strip.state = rememberPageStripState(initialPage, onFocusedPageChange = { strip.focusChanges += it })
            Box(Modifier.size(width, height).testTag(VIEWPORT)) {
                PageStrip(strip.state, strip.decoder, onTap = {}, modifier = Modifier.fillMaxSize())
            }
        }
        waitForIdle()
        if (dragBy != 0f) {
            onNodeWithTag(VIEWPORT).performTouchInput {
                swipeLeft(startX = centerX + dragBy / 2, endX = centerX - dragBy / 2, durationMillis = 1000)
            }
            mainClock.advanceTimeBy(TAP_SETTLE_MS)
            waitForIdle()
        }
        val focusedPage = strip.state.focusedPage

        mainClock.autoAdvance = false
        val frames = mutableListOf(resizeFrame(strip))
        for (newHeight in heights.drop(1)) {
            height = newHeight
            mainClock.advanceTimeByFrame()
            frames += resizeFrame(strip)
        }
        assertEquals(focusedPage, strip.state.focusedPage, "a resize doesn't move the focus")

        // Nothing moves once the animation has stopped.
        mainClock.advanceTimeBy(TURN_SETTLE_MS)
        mainClock.autoAdvance = true
        waitForIdle()
        val settled = resizeFrame(strip)
        assertEquals(frames.last().offset, settled.offset, RESIZE_TOLERANCE_PX, "no snap after the animation")
        frames += settled
        return frames.also { assertSmoothResize(it, focusedPage) }
    }

    private fun ComposeUiTest.resizeFrame(strip: Strip): ResizeFrame {
        val scale = density.density
        val viewport = onNodeWithTag(VIEWPORT).getUnclippedBoundsInRoot()
        val firstPage = onNodeWithContentDescription("page 1").getUnclippedBoundsInRoot()
        val layout = PageStripLayout(
            pageCount = strip.decoder.pageCount,
            pageAspect = strip.decoder.pageAspectRatio,
            viewportWidth = (viewport.right - viewport.left).value * scale,
            viewportHeight = (viewport.bottom - viewport.top).value * scale,
        )
        return ResizeFrame(layout, (viewport.left - firstPage.left).value * scale, strip.state.canTurnForward)
    }

    /**
     * Every frame sits where [resize] puts it, applied frame by frame from the first, within
     * [RESIZE_TOLERANCE_PX]; no frame moves further than the strip's own change in width explains;
     * and the forward Turn control never changes.
     */
    private fun assertSmoothResize(frames: List<ResizeFrame>, focusedPage: Int) {
        var expected = frames.first().offset
        frames.zipWithNext().forEachIndexed { index, (before, after) ->
            expected = resize(before.layout, expected, after.layout, focusedPage).offset
            val frame = index + 1
            assertEquals(expected, after.offset, RESIZE_TOLERANCE_PX, "frame $frame sits where resize says")
            val explained = abs(after.layout.stripWidth - before.layout.stripWidth) + RESIZE_TOLERANCE_PX
            assertTrue(
                abs(after.offset - before.offset) <= explained,
                "frame $frame moves ${after.offset - before.offset}, more than the size change explains ($explained)",
            )
            assertEquals(before.canTurnForward, after.canTurnForward, "canTurnForward flips at frame $frame")
        }
    }

    /** From [start] to [end] and back over 24 frames, like an app's chrome hiding and showing. */
    private fun heightsThereAndBack(start: Dp, end: Dp): List<Dp> {
        val there = (0..RESIZE_FRAMES).map { start + (end - start) * (it / RESIZE_FRAMES.toFloat()) }
        return there + there.reversed().drop(1)
    }

    /** Portrait at 300 wide: the Pages stay 300 wide, limited by the width. */
    private val narrowHeights = heightsThereAndBack(500.dp, 420.dp)

    /** Landscape at 400 wide: the Pages grow from 231 to 262 wide, one fitting fully throughout. */
    private val wideHeights = heightsThereAndBack(300.dp, 340.dp)

    @Test
    fun `an animated resize in a narrow viewport moves smoothly from a turn's position`() = runComposeUiTest {
        animateResize(width = 300.dp, heights = narrowHeights, initialPage = 2, dragBy = 0f)
    }

    @Test
    fun `an animated resize in a narrow viewport moves smoothly after a part swipe`() = runComposeUiTest {
        val frames = animateResize(width = 300.dp, heights = narrowHeights, initialPage = 2, dragBy = 80f)
        val start = frames.first()
        assertTrue(start.offset % start.layout.pageWidth > 1f, "the swipe left the strip between Pages")
    }

    @Test
    fun `an animated resize in a wide viewport moves smoothly from a turn's position`() = runComposeUiTest {
        animateResize(width = 400.dp, heights = wideHeights, initialPage = 2, dragBy = 0f)
    }

    @Test
    fun `an animated resize in a wide viewport moves smoothly after a part swipe`() = runComposeUiTest {
        val frames = animateResize(width = 400.dp, heights = wideHeights, initialPage = 2, dragBy = 90f)
        // Page 3 starts just inside the left edge; growing, it would cross it, so it's held there.
        val tallest = frames.maxBy { it.layout.pageWidth }
        assertEquals(tallest.layout.pageStart(2), tallest.offset, RESIZE_TOLERANCE_PX, "page 3 is held whole")
    }

    /** Presses Right on Page 2 of a 300 x 500 strip, and halfway through the Turn animates its size. */
    private fun ComposeUiTest.turnDuringResize(endWidth: Dp) {
        val strip = Strip(FlatColourDecoder())
        val startWidth = 300.dp
        var width by mutableStateOf(startWidth)
        var height by mutableStateOf(500.dp)
        setContent {
            strip.state = rememberPageStripState(initialPage = 1, onFocusedPageChange = {})
            Box(Modifier.size(width, height).testTag(VIEWPORT)) {
                PageStrip(strip.state, strip.decoder, onTap = {}, modifier = Modifier.fillMaxSize())
            }
        }
        waitForIdle()
        mainClock.autoAdvance = false

        onNodeWithTag(VIEWPORT).performKeyInput { pressKey(Key.DirectionRight) }
        mainClock.advanceTimeBy(HALF_TURN_MS)
        repeat(RESIZE_FRAMES) { frame ->
            val progress = (frame + 1) / RESIZE_FRAMES.toFloat()
            width = startWidth + (endWidth - startWidth) * progress
            height = 500.dp - 60.dp * progress
            mainClock.advanceTimeByFrame()
        }
        mainClock.advanceTimeBy(TURN_SETTLE_MS)
        mainClock.autoAdvance = true
        waitForIdle()

        assertEquals(2, strip.state.focusedPage)
        assertTrue(distanceFromCentre(2) < 1.dp, "page 3 has landed in the centre")
    }

    @Test
    fun `a turn in flight when the height changes carries on to its page`() = runComposeUiTest {
        turnDuringResize(endWidth = 300.dp)
    }

    @Test
    fun `a turn in flight when the width changes lands on its page`() = runComposeUiTest {
        turnDuringResize(endWidth = 330.dp)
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

    private companion object {
        /** Well inside a Turn's animation. */
        const val QUICK_REPEAT_MS = 100L

        const val HALF_TURN_MS = 125L

        /** Longer than the wait for a second tap of a double tap. */
        const val TAP_SETTLE_MS = 1000L

        /** Longer than a Turn's animation. */
        const val TURN_SETTLE_MS = 400L

        const val VIEWPORT = "viewport"

        /** Frames each way of an animated resize. */
        const val RESIZE_FRAMES = 12

        /**
         * How far a frame may sit from the rule during a resize: a Page node's bounds are read in Dp
         * from a layout placed on whole pixels.
         */
        const val RESIZE_TOLERANCE_PX = 1f

        /** Wheel notches per zoom gesture in the tests. */
        const val WHEEL_NOTCHES = 3
    }
}
