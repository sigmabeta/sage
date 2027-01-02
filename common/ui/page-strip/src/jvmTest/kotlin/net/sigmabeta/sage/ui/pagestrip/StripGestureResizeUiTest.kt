package net.sigmabeta.sage.ui.pagestrip

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Gestures on a strip that has been resized and can't settle at its new size yet, as a finger is down or the
 * resize is only just over: what is under the finger stays under it, across and up and down.
 */
@OptIn(ExperimentalTestApi::class)
class StripGestureResizeUiTest {
    /** A strip that is resized [from] a size [to] another, showing Page 3 at [zoom]. */
    private data class Case(val from: DpSize, val to: DpSize, val zoom: Float = 1f, val snapToPages: Boolean = false)

    private fun ComposeUiTest.open(case: Case): SizedStrip {
        val sized = SizedStrip(case.from.width, case.from.height)
        show(sized, initialPage = 2, snapToPages = case.snapToPages)
        if (case.zoom != 1f) zoomIn(sized.strip, case.zoom)
        mainClock.autoAdvance = false
        return sized
    }

    private fun ComposeUiTest.resize(sized: SizedStrip, case: Case) = repeat(RESIZE_STEPS) { step ->
        val part = (step + 1) / RESIZE_STEPS.toFloat()
        sized.width = case.from.width + (case.to.width - case.from.width) * part
        sized.height = case.from.height + (case.to.height - case.from.height) * part
        mainClock.advanceTimeByFrame()
    }

    private fun ComposeUiTest.rest() {
        mainClock.autoAdvance = true
        mainClock.advanceTimeBy(TAP_SETTLE_MS)
        waitForIdle()
    }

    /** The point of the strip drawn [at] a place in the viewport, in Pages across from Page 1 and down from its top. */
    private fun ComposeUiTest.pointAt(at: Offset): Offset {
        val first = onNodeWithContentDescription("page 1").getUnclippedBoundsInRoot()
        val width = pageWidth()
        return Offset(
            x = (at.x / stripDensity - first.left.value) / width,
            y = (at.y / stripDensity - first.top.value) / (width / FLAT_ASPECT),
        )
    }

    /** A Page's width as drawn, zoom and all, in dp. */
    private fun ComposeUiTest.pageWidth(): Float {
        fun left(page: Int) = onNodeWithContentDescription("page $page").getUnclippedBoundsInRoot().left
        return (left(2) - left(1)).value
    }

    private fun ComposeUiTest.assertUnder(finger: Offset, point: Offset, what: String) {
        val apart = (pointAt(finger) - point) * pageWidth()
        assertTrue(abs(apart.x) < NEAR && abs(apart.y / FLAT_ASPECT) < NEAR, "$what: $apart dp from the finger")
    }

    private fun ComposeUiTest.assertDragFollows(case: Case, by: Offset) {
        val sized = open(case)
        var finger = Offset(px(case.to.width) / 2, px(case.to.height) / 2)
        fun move(delta: Offset) {
            finger += delta
            onNodeWithTag(VIEWPORT).performTouchInput { moveTo(finger) }
            mainClock.advanceTimeByFrame()
            mainClock.advanceTimeByFrame()
        }
        onNodeWithTag(VIEWPORT).performTouchInput { down(finger) }
        mainClock.advanceTimeByFrame()
        resize(sized, case)
        // Past touch slop, which may take some of the first move.
        move(by / 5f)
        val point = pointAt(finger)
        repeat(4) {
            move(by / 5f)
            assertUnder(finger, point, "$case, after ${it + 1} moves")
        }
        onNodeWithTag(VIEWPORT).performTouchInput { cancel() }
    }

    @Test
    fun `a free drag follows the finger in a viewport that got shorter`() = runComposeUiTest {
        assertDragFollows(Case(LANDSCAPE, LANDSCAPE_BARS), Offset(-px(100.dp), 0f))
    }

    @Test
    fun `a free drag follows the finger in a viewport that got taller and wider`() = runComposeUiTest {
        assertDragFollows(Case(LANDSCAPE_RAIL, LANDSCAPE), Offset(-px(100.dp), 0f))
    }

    @Test
    fun `a free drag follows the finger in a portrait viewport`() = runComposeUiTest {
        assertDragFollows(Case(PORTRAIT, PORTRAIT_BARS), Offset(px(100.dp), 0f))
    }

    @Test
    fun `a paging drag follows the finger where a Page is narrower than the viewport now`() = runComposeUiTest {
        assertDragFollows(
            Case(DpSize(560.dp, 800.dp), DpSize(560.dp, 656.dp), snapToPages = true),
            Offset(-px(100.dp), 0f),
        )
    }

    @Test
    fun `a zoomed drag follows the finger in both directions`() = runComposeUiTest {
        assertDragFollows(Case(PORTRAIT, PORTRAIT_BARS, zoom = 3f), Offset(px(60.dp), -px(100.dp)))
    }

    @Test
    fun `a zoomed drag follows the finger where both sides changed`() = runComposeUiTest {
        assertDragFollows(Case(LANDSCAPE, LANDSCAPE_RAIL, zoom = 3f), Offset(px(100.dp), px(75.dp)))
    }

    @Test
    fun `a fling starts at the speed of the finger`() {
        fun distances(case: Case): List<Float> {
            val moved = mutableListOf<Float>()
            runComposeUiTest {
                val sized = open(case)
                val start = Offset(px(case.to.width) / 2, px(case.to.height) / 2)
                onNodeWithTag(VIEWPORT).performTouchInput { down(start) }
                mainClock.advanceTimeByFrame()
                resize(sized, case)
                onNodeWithTag(VIEWPORT).performTouchInput {
                    repeat(6) { moveBy(Offset(-px(16.dp), 0f), delayMillis = 16) }
                    up()
                }
                mainClock.advanceTimeByFrame()
                mainClock.advanceTimeByFrame()
                val released = announcedOffset()
                repeat(5) {
                    mainClock.advanceTimeByFrame()
                    moved += announcedOffset() - released
                }
            }
            return moved
        }
        val steady = distances(Case(LANDSCAPE_BARS, LANDSCAPE_BARS))
        val resized = distances(Case(LANDSCAPE, LANDSCAPE_BARS))
        assertTrue(steady.last() > 20f, "no fling: $steady")
        assertEquals(steady.last(), resized.last(), steady.last() * 0.08f, "$resized instead of $steady")
    }

    @Test
    fun `a double tap zooms around the finger`() = listOf(
        Case(LANDSCAPE, LANDSCAPE_BARS),
        Case(LANDSCAPE_RAIL, LANDSCAPE),
        Case(DpSize(300.dp, 400.dp), DpSize(300.dp, 340.dp)),
    ).forEach { case ->
        runComposeUiTest {
            val sized = open(case)
            resize(sized, case)
            val finger = Offset(px(case.to.width) * 0.3f, px(case.to.height) * 0.75f)
            val point = pointAt(finger)
            val width = pageWidth()
            onNodeWithTag(VIEWPORT).performTouchInput {
                down(finger)
                up()
                advanceEventTime(60)
                down(finger)
                up()
            }
            repeat(3) { mainClock.advanceTimeByFrame() }
            repeat(ZOOM_FRAMES) {
                mainClock.advanceTimeByFrame()
                assertUnder(finger, point, "$case, frame $it")
            }
            rest()
            assertTrue(pageWidth() > width * 1.3f, "$case: no zoom")
            assertUnder(finger, point, "$case, at rest")
        }
    }

    @Test
    fun `a pinch zooms around the fingers`() = listOf(
        Case(LANDSCAPE, LANDSCAPE_BARS),
        Case(LANDSCAPE, LANDSCAPE_RAIL, zoom = 1.5f),
        Case(PORTRAIT, PORTRAIT_BARS, zoom = 2f),
    ).forEach { case ->
        runComposeUiTest {
            val sized = open(case)
            val middle = Offset(px(case.to.width) * 0.3f, px(case.to.height) * 0.7f)
            var apart = Offset(px(30.dp), px(20.dp))
            onNodeWithTag(VIEWPORT).performTouchInput {
                down(0, middle - apart)
                down(1, middle + apart)
            }
            mainClock.advanceTimeByFrame()
            resize(sized, case)
            val point = pointAt(middle)
            val width = pageWidth()
            repeat(6) {
                apart *= 1.1f
                onNodeWithTag(VIEWPORT).performTouchInput {
                    updatePointerTo(0, middle - apart)
                    updatePointerTo(1, middle + apart)
                    move()
                }
                repeat(2) { mainClock.advanceTimeByFrame() }
                assertUnder(middle, point, "$case, step $it")
            }
            assertTrue(pageWidth() > width * 1.3f, "$case: no zoom")
            onNodeWithTag(VIEWPORT).performTouchInput { cancel() }
        }
    }

    @Test
    fun `the wheel zooms around the pointer`() = runComposeUiTest {
        val case = Case(LANDSCAPE, LANDSCAPE_BARS)
        val sized = open(case)
        val pointer = Offset(px(case.to.width) * 0.3f, px(case.to.height) * 0.75f)
        onNodeWithTag(VIEWPORT).performKeyInput { keyDown(Key.CtrlLeft) }
        onNodeWithTag(VIEWPORT).performMouseInput { moveTo(pointer) }
        resize(sized, case)
        val point = pointAt(pointer)
        val width = pageWidth()
        onNodeWithTag(VIEWPORT).performMouseInput { scroll(-1f) }
        repeat(3) { mainClock.advanceTimeByFrame() }
        assertUnder(pointer, point, "just after the wheel")
        onNodeWithTag(VIEWPORT).performKeyInput { keyUp(Key.CtrlLeft) }
        rest()
        assertTrue(pageWidth() > width * 1.05f, "no zoom")
        assertUnder(pointer, point, "at rest")
    }

    @Test
    fun `a scroll by a distance is of that distance as drawn`() = listOf(
        Case(LANDSCAPE, LANDSCAPE_BARS),
        Case(LANDSCAPE_RAIL, LANDSCAPE),
        Case(PORTRAIT, PORTRAIT_BARS, zoom = 2f),
    ).forEach { case ->
        runComposeUiTest {
            val sized = open(case)
            resize(sized, case)
            val before = announcedOffset()
            scroller().performSemanticsAction(SemanticsActions.ScrollBy) { assertTrue(it(px(100.dp), 0f)) }
            repeat(3) { mainClock.advanceTimeByFrame() }
            assertEquals(px(100.dp), announcedOffset() - before, 1f, "$case")
        }
    }

    private companion object {
        const val RESIZE_STEPS = 8
        const val ZOOM_FRAMES = 30

        /** In dp: the Pages are placed on whole pixels. */
        const val NEAR = 1.5f

        /** A phone's, without the bars and with them. The last has a rail beside it too. */
        val LANDSCAPE = DpSize(800.dp, 360.dp)
        val LANDSCAPE_BARS = DpSize(800.dp, 300.dp)
        val LANDSCAPE_RAIL = DpSize(720.dp, 300.dp)
        val PORTRAIT = DpSize(360.dp, 760.dp)
        val PORTRAIT_BARS = DpSize(330.dp, 600.dp)
    }
}
