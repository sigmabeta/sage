package net.sigmabeta.sage.ui.pagestrip

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.times
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

/** A strip beside bars that slide out and back in: it is resized in both directions in each of many frames. */
@OptIn(ExperimentalTestApi::class)
class StripSlideUiTest {
    private fun ComposeUiTest.slide(sized: SizedStrip, to: DpSize, frames: Int = SLIDE_FRAMES, look: () -> Unit = {}) {
        val from = DpSize(sized.width, sized.height)
        mainClock.autoAdvance = false
        repeat(frames) { frame ->
            val part = (frame + 1) / SLIDE_FRAMES.toFloat()
            sized.width = from.width + part * (to.width - from.width)
            sized.height = from.height + part * (to.height - from.height)
            mainClock.advanceTimeByFrame()
            look()
        }
    }

    private fun ComposeUiTest.rest() {
        mainClock.autoAdvance = true
        mainClock.advanceTimeBy(TAP_SETTLE_MS)
        waitForIdle()
    }

    private fun SizedStrip.spot() = checkNotNull(strip.state.strip.drawnScroll)

    @Test
    fun `however often it is resized and back the strip ends where it was`() = runComposeUiTest {
        // Two Pages fit beside the bars and not quite without them.
        val sized = SizedStrip(BESIDE.width, BESIDE.height)
        show(sized, initialPage = 0)
        press(Key.DirectionRight)
        onNodeWithTag(VIEWPORT).performTouchInput {
            down(center)
            repeat(4) { moveBy(Offset(-px(25.dp), 0f), delayMillis = SLOW_MOVE_MS) }
            up()
        }
        rest()
        val (layout, offset) = sized.spot()
        val focused = sized.strip.state.focusedPage

        repeat(5) {
            slide(sized, WHOLE)
            rest()
            slide(sized, BESIDE)
            rest()
        }
        assertEquals(layout, sized.spot().first)
        assertEquals(offset, sized.spot().second, 0.1f)
        assertEquals(focused, sized.strip.state.focusedPage)
    }

    @Test
    fun `a strip of several documents ends where it was`() = runComposeUiTest {
        val strip = showDocumentStrip(
            documents = listOf(document(1), document(2), document(3)),
            initialKey = 2L,
            initialPage = 0,
            width = BESIDE.width,
            height = BESIDE.height,
        )
        val before = pageBounds(2L, 0)
        listOf(WHOLE, BESIDE).forEach { to ->
            mainClock.autoAdvance = false
            val from = DpSize(strip.width, strip.height)
            repeat(SLIDE_FRAMES) { frame ->
                val part = (frame + 1) / SLIDE_FRAMES.toFloat()
                strip.width = from.width + part * (to.width - from.width)
                strip.height = from.height + part * (to.height - from.height)
                mainClock.advanceTimeByFrame()
                assertTrue(isFullyVisible(2L, 0), "the focused Page is cut off on the way to $to")
            }
            rest()
        }
        assertEquals(before, pageBounds(2L, 0))
        assertEquals(StripFocus(2L, 0), strip.state.focused)
    }

    @Test
    fun `the strip moves steadily across a change in how many Pages fit`() = runComposeUiTest {
        val sized = SizedStrip(BESIDE.width, BESIDE.height)
        show(sized, initialPage = 2)
        assertEquals(2, sized.spot().first.fullyVisibleCount(0))

        listOf(WHOLE, BESIDE).forEach { to ->
            val offsets = mutableListOf(announcedOffset())
            slide(sized, to) {
                offsets += announcedOffset()
                assertTrue(isFullyVisible(2), "the focused Page is cut off: $offsets")
            }
            val end = offsets.last()
            rest()
            assertEquals(end, announcedOffset(), RESIZE_TOLERANCE_PX, "the strip jumped as it came to rest")
            val steps = offsets.zipWithNext { a, b -> abs(b - a) }
            assertTrue(steps.max() < 3 * (steps.sum() / steps.size) + 1f, "the strip jumped: $offsets")
        }
    }

    @Test
    fun `a Turn in the middle of a slide lands on its Page`() = runComposeUiTest {
        val sized = SizedStrip(300.dp, 420.dp)
        show(sized, initialPage = 1)
        slide(sized, DpSize(380.dp, 500.dp), frames = SLIDE_FRAMES / 3)
        onNodeWithTag(VIEWPORT).performKeyInput { pressKey(Key.DirectionRight) }
        val apart = mutableListOf<Float>()
        slide(sized, DpSize(380.dp, 500.dp)) { apart += distanceFromCentre(2).value }
        rest()

        assertEquals(2, sized.strip.state.focusedPage)
        assertTrue(distanceFromCentre(2) < 1.dp, "page 3 is not in the centre")
        val steps = apart.zipWithNext { a, b -> a - b }
        assertTrue(steps.all { it in -2f..apart.first() / 3 }, "the Turn jumped: $apart")
    }

    @Test
    fun `nothing is decoded while the size changes and each tile once when it rests`() = runComposeUiTest {
        // The smaller Page is sharp at a quarter of the document's own size, the larger one at half of it.
        val small = DpSize((480 / stripDensity).dp, (900 / stripDensity).dp)
        val large = DpSize((600 / stripDensity).dp, (1_100 / stripDensity).dp)
        val sized = SizedStrip(small.width, small.height)
        show(sized, initialPage = 1)
        listOf(large, small).forEach { to ->
            val before = sized.strip.decoder.requests.size
            slide(sized, to) { assertEquals(before, sized.strip.decoder.requests.size, "decoded on the way to $to") }
            rest()
            val decoded = sized.strip.decoder.requests.drop(before)
            println("Decodes at rest at ${to.width * stripDensity} wide: ${decoded.size}, before: $before")
            assertTrue(decoded.isNotEmpty(), "the Pages were not sharpened at $to")
            assertEquals(decoded.distinct(), decoded, "decoded twice at $to")
        }
    }

    @Test
    fun `the Page is drawn in every frame`() = runComposeUiTest {
        val sized = SizedStrip(300.dp, 400.dp)
        show(sized, initialPage = 1)
        listOf(DpSize(360.dp, 480.dp), DpSize(300.dp, 400.dp)).forEach { to ->
            slide(sized, to) { assertNotEquals(Color.Black, colourAtCentre()) }
            repeat(SLIDE_FRAMES) {
                mainClock.advanceTimeByFrame()
                assertEquals(Color.Gray, colourAtCentre(), "after the slide to $to, frame $it")
            }
            rest()
        }
    }

    @Test
    fun `a strip between two Pages comes to rest on one`() = listOf(-180.dp, 180.dp).forEach { by ->
        runComposeUiTest {
            val sized = SizedStrip(TALL_BESIDE.width, TALL_BESIDE.height)
            show(sized, initialPage = 2)
            drag(0.dp, by, SLOW_DRAG_MS)
            assertFalse(isOnAPage(), "the drag left the strip on a Page")
            val focused = sized.strip.state.focusedPage

            slide(sized, TALL_WHOLE)
            val offsets = mutableListOf(announcedOffset())
            repeat(REST_FRAMES) {
                mainClock.advanceTimeByFrame()
                offsets += announcedOffset()
            }
            rest()
            assertTrue(isOnAPage(), "the strip rests between Pages: $offsets")
            assertTrue(distanceFromCentre(focused) < 1.dp, "the focused Page is not the one shown")
            assertEquals(focused, sized.strip.state.focusedPage)
            val steps = offsets.zipWithNext { a, b -> abs(b - a) }
            assertTrue(steps.max() < px(560.dp) / 8, "the strip jumped: $offsets")
        }
    }

    @Test
    fun `a strip on a Page is where it was after a size at which a Page fills its width`() = runComposeUiTest {
        val sized = SizedStrip(TALL_BESIDE.width, TALL_BESIDE.height)
        show(sized, initialPage = 2)
        // The Page is whole, and not quite in the middle.
        drag(0.dp, 20.dp, SLOW_DRAG_MS)
        val before = announcedOffset()
        val focused = sized.strip.state.focusedPage
        repeat(3) {
            slide(sized, TALL_WHOLE)
            rest()
            assertTrue(isOnAPage(), "the strip rests between Pages")
            slide(sized, TALL_BESIDE)
            rest()
            assertEquals(before, announcedOffset(), 0.1f)
            assertEquals(focused, sized.strip.state.focusedPage)
        }
    }

    private companion object {
        const val SLIDE_FRAMES = 20

        /** Longer than the strip takes to settle and to Turn. */
        const val REST_FRAMES = 40

        /** Pages are 385 wide, then 423. */
        val BESIDE = DpSize(790.dp, 500.dp)
        val WHOLE = DpSize(830.dp, 550.dp)

        /** A Page is narrower than the first and as wide as the second. */
        val TALL_BESIDE = DpSize(560.dp, 656.dp)
        val TALL_WHOLE = DpSize(560.dp, 800.dp)
    }
}
