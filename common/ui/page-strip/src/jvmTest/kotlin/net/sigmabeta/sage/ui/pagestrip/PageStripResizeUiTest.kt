package net.sigmabeta.sage.ui.pagestrip

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.swipe
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The page strip resized: by steps, animated frame by frame (see [resize]), during a Turn and during
 * a free drag.
 */
@OptIn(ExperimentalTestApi::class)
class PageStripResizeUiTest {
    @Test
    fun `a resize keeps the focused page focused and whole`() = runComposeUiTest {
        val strip = Strip(FlatColourDecoder())
        var width by mutableStateOf(400.dp)
        setTestContent {
            strip.state = rememberPageStripState(initialPage = 3, onFocusedPageChange = { strip.focusChanges += it })
            Box(Modifier.viewport(width, 300.dp)) {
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
    private data class ResizeFrame(
        val layout: PageStripLayout,
        val offset: Float,
        val canTurnForward: Boolean,
        /** Page 1's top, from the viewport's top, in pixels. */
        val pageTop: Float,
    )

    /**
     * Shows five Pages at [width] x [heights].first() on [initialPage], optionally drags the strip by
     * [dragBy] (to leave a position no Turn would land on), then steps the height through
     * [heights], one frame each, and records every frame.
     */
    private fun ComposeUiTest.animateResize(
        width: Dp,
        heights: List<Dp>,
        initialPage: Int,
        dragBy: Dp,
        snapToPages: Boolean = true,
    ): List<ResizeFrame> {
        val strip = Strip(FlatColourDecoder())
        var height by mutableStateOf(heights.first())
        setTestContent {
            strip.state = rememberPageStripState(initialPage, onFocusedPageChange = { strip.focusChanges += it })
            Box(Modifier.viewport(width, height)) {
                PageStrip(
                    strip.state,
                    strip.decoder,
                    onTap = {},
                    modifier = Modifier.fillMaxSize(),
                    snapToPages = snapToPages,
                )
            }
        }
        waitForIdle()
        if (dragBy != 0.dp) {
            onNodeWithTag(VIEWPORT).performTouchInput {
                swipeLeft(startX = centerX + px(dragBy) / 2, endX = centerX - px(dragBy) / 2, durationMillis = 1000)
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
        // Bounds come in the strip's dp, whatever the host's density.
        val scale = stripDensity
        val viewport = onNodeWithTag(VIEWPORT).getUnclippedBoundsInRoot()
        val firstPage = onNodeWithContentDescription("page 1").getUnclippedBoundsInRoot()
        val layout = PageStripLayout(
            pageCount = strip.decoder.pageCount,
            pageAspect = strip.decoder.pageAspectRatio,
            viewportWidth = (viewport.right - viewport.left).value * scale,
            viewportHeight = (viewport.bottom - viewport.top).value * scale,
        )
        return ResizeFrame(
            layout = layout,
            offset = (viewport.left - firstPage.left).value * scale,
            canTurnForward = strip.state.canTurnForward,
            pageTop = (firstPage.top - viewport.top).value * scale,
        )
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
            val pageHeight = after.layout.pageWidth / after.layout.pageAspect
            val centredTop = (after.layout.viewportHeight - pageHeight) / 2f
            assertEquals(centredTop, after.pageTop, RESIZE_TOLERANCE_PX, "page 1 is centred vertically at frame $frame")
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
        animateResize(width = 300.dp, heights = narrowHeights, initialPage = 2, dragBy = 0.dp)
    }

    @Test
    fun `an animated resize in a narrow viewport moves smoothly after a part swipe`() = runComposeUiTest {
        // Free scrolling: paging would settle the swipe on a Page.
        val frames = animateResize(
            width = 300.dp,
            heights = narrowHeights,
            initialPage = 2,
            dragBy = 80.dp,
            snapToPages = false,
        )
        val start = frames.first()
        assertTrue(start.offset % start.layout.pageWidth > 1f, "the swipe left the strip between Pages")
    }

    @Test
    fun `an animated resize in a wide viewport moves smoothly from a turn's position`() = runComposeUiTest {
        animateResize(width = 400.dp, heights = wideHeights, initialPage = 2, dragBy = 0.dp)
    }

    @Test
    fun `an animated resize in a wide viewport moves smoothly after a part swipe`() = runComposeUiTest {
        // Page 3 starts just inside the left edge; growing, it would cross it, so it's held there.
        // It crosses only if it starts within 24 dp of the edge (200 - 200 * 231 / 262); the swipe
        // leaves it about 14 dp in after touch slop, or 8 dp with a phone's smaller slop.
        val frames = animateResize(width = 400.dp, heights = wideHeights, initialPage = 2, dragBy = 85.dp)
        val tallest = frames.maxBy { it.layout.pageWidth }
        assertEquals(tallest.layout.pageStart(2), tallest.offset, RESIZE_TOLERANCE_PX, "page 3 is held whole")
    }

    /** Presses Right on Page 2 of a 300 x 500 strip, and halfway through the Turn animates its size. */
    private fun ComposeUiTest.turnDuringResize(endWidth: Dp) {
        val strip = Strip(FlatColourDecoder())
        val startWidth = 300.dp
        var width by mutableStateOf(startWidth)
        var height by mutableStateOf(500.dp)
        setTestContent {
            strip.state = rememberPageStripState(initialPage = 1, onFocusedPageChange = {})
            Box(Modifier.viewport(width, height)) {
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
    fun `an animated resize across a change in how many pages fit moves smoothly`() = runComposeUiTest {
        // 400 wide: Pages grow from 192 to 208 wide, so two fit fully at first and then only one.
        val frames = animateResize(
            width = 400.dp,
            heights = heightsThereAndBack(250.dp, 270.dp),
            initialPage = 2,
            dragBy = 0.dp,
        )
        assertEquals(setOf(1, 2), frames.map { it.layout.fullyVisibleCount }.toSet(), "the resize crosses 2 to 1")
    }

    @Test
    fun `a resize during a free drag doesn't stop the drag`() = runComposeUiTest {
        val sized = SizedStrip(width = 400.dp, height = 300.dp)
        show(sized, initialPage = 2)
        mainClock.autoAdvance = false
        onNodeWithTag(VIEWPORT).performTouchInput {
            down(center)
            repeat(2) { moveBy(Offset(-px(40.dp), 0f)) }
        }
        mainClock.advanceTimeByFrame()
        val beforeResize = announcedOffset()

        // A width change: in a wide viewport the Pages keep their size, so only the strip's resize
        // rule moves it. (A height change resizes the Pages, and telephoto itself then cancels the
        // drag as it rescales its offset.) The drag left Page 3 just inside the left edge, so the
        // shrinking viewport would cut it off, and the rule holds it whole.
        repeat(8) {
            sized.width -= 2.dp
            mainClock.advanceTimeByFrame()
        }
        onNodeWithTag(VIEWPORT).performTouchInput { repeat(2) { moveBy(Offset(-px(50.dp), 0f)) } }
        mainClock.advanceTimeByFrame()
        val moved = announcedOffset() - beforeResize
        onNodeWithTag(VIEWPORT).performTouchInput { up() }
        mainClock.autoAdvance = true
        waitForIdle()

        assertTrue(moved > px(70.dp), "the drag still moves the strip after the resize: $moved")
    }
}
