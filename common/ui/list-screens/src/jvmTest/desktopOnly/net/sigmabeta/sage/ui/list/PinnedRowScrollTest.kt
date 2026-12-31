package net.sigmabeta.sage.ui.list

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ComposeUiTestConfig
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SkikoComposeUiTest
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.dp
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestResult
import kotlinx.coroutines.withTimeoutOrNull
import net.sigmabeta.sage.appcomm.ActionSink
import net.sigmabeta.sage.appcomm.SageAction
import net.sigmabeta.sage.components.ListModel
import net.sigmabeta.sage.list.ColumnType
import net.sigmabeta.sage.list.ListStateActual
import net.sigmabeta.sage.testing.withMainDispatcher
import java.awt.Canvas
import java.awt.event.MouseEvent
import java.awt.event.MouseWheelEvent
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * A focused row stays composed after it scrolls out of view. Scrolling must never slide it over the
 * rows that are in view, while a change of order still animates, for a focused row in view too.
 * Rows are 50dp in a 300x400dp window with 16dp of padding above the first and below the last; the regular grid adds
 * 8dp of spacing.
 */
@OptIn(ExperimentalTestApi::class)
class PinnedRowScrollTest {
    private class Row(override val dataId: Long) : ListModel() {
        override val columns = 1
    }

    private object NoSink : ActionSink {
        override fun sendAction(action: SageAction) = Unit
    }

    /** The screens under test, with the distance between two lines and the cells on each line. */
    private enum class Screen(val pitch: Float, val lanes: Int) {
        LIST(pitch = 50f, lanes = 1),
        GRID(pitch = 58f, lanes = 2),
        STAGGERED_GRID(pitch = 50f, lanes = 2),
    }

    private var items by mutableStateOf<List<ListModel>>(List(ROW_COUNT) { Row(it.toLong()) })
    private val compositions = mutableMapOf<Long, Int>()

    /** Adds an empty sibling to row 0 that carries the same row modifier. */
    private var rowHasSibling by mutableStateOf(false)

    private val cell: @Composable (ListModel, ActionSink, Boolean, Modifier, PaddingValues) -> Unit =
        { model, _, _, modifier, _ ->
            compositions[model.dataId] = (compositions[model.dataId] ?: 0) + 1
            Box(
                modifier
                    .fillMaxWidth()
                    .height(ROW_HEIGHT.dp)
                    .testTag("row-${model.dataId}")
                    .clickable { },
            )
            if (rowHasSibling && model.dataId == 0L) Box(modifier.height(0.dp))
        }

    /**
     * Runs [block] with timeouts on the test clock, not only frames and delays. After each notch the list waits up to
     * 50ms for the next one, by default in real time: a notch sent just as that wait ends is lost, and every row ends
     * up a notch away from where it belongs. The main dispatcher controls those timeouts because this module's build
     * sets `kotlinx.coroutines.main.delay`. It is set inside the test body so that the time limit of the test itself
     * stays in real time.
     */
    private fun runOnTestClock(block: suspend ComposeUiTest.() -> Unit): TestResult {
        val dispatcher = StandardTestDispatcher()
        return runComposeUiTest(ComposeUiTestConfig(effectContext = dispatcher)) {
            withMainDispatcher(dispatcher) { block() }
        }
    }

    private fun ComposeUiTest.render(screen: Screen) = setContent {
        val modifier = Modifier.testTag(SCREEN)
        Box(Modifier.width(300.dp).height(VIEWPORT_HEIGHT.dp)) {
            if (screen == Screen.LIST) {
                val state = ListStateActual(columnType = ColumnType.One, listItems = items.toImmutableList())
                ListScreen(state, NoSink, false, 0.dp, modifier, itemContent = cell)
            } else {
                val state = ListStateActual(columnType = ColumnType.Regular(150), listItems = items.toImmutableList())
                val staggered = screen == Screen.STAGGERED_GRID
                GridScreen(state, NoSink, false, screen.lanes, staggered, false, 0.dp, modifier, itemContent = cell)
            }
        }
    }

    /** The top of row [id], or null when the last layout did not place it. */
    private fun ComposeUiTest.topOrNull(id: Int): Float? =
        onAllNodesWithTag("row-$id").fetchSemanticsNodes()
            .singleOrNull { it.layoutInfo.isPlaced }
            ?.positionInRoot?.y

    /** Where row [id] belongs, worked out from another row that is wholly in view. */
    private fun ComposeUiTest.expectedTop(screen: Screen, id: Int): Float =
        (0 until ROW_COUNT).firstNotNullOf { other ->
            topOrNull(other)
                ?.takeIf { other != id && it >= 0f && it + ROW_HEIGHT <= VIEWPORT_HEIGHT }
                ?.let { it + (id / screen.lanes - other / screen.lanes) * screen.pitch }
        }

    /** How far a notch scrolls depends on the platform: 20dp here on Linux, 10dp on macOS. */
    private fun ComposeUiTest.wheel(notches: Float) =
        onNodeWithTag(SCREEN).performMouseInput {
            moveTo(center)
            scroll(notches)
        }

    /** A trackpad step: unlike a wheel notch, all of it is scrolled at once, before rows recompose. */
    @OptIn(InternalComposeUiApi::class)
    private fun ComposeUiTest.trackpad(delta: Float) {
        val preciseEvent = MouseWheelEvent(
            Canvas(), MouseEvent.MOUSE_WHEEL, 0L, 0, 0, 0, 0, 0, 0, false,
            MouseWheelEvent.WHEEL_UNIT_SCROLL, 1, 0, 0.5,
        )
        runOnUiThread {
            (this as SkikoComposeUiTest).scene.sendPointerEvent(
                eventType = PointerEventType.Scroll,
                position = Offset(VIEWPORT_HEIGHT / 4, VIEWPORT_HEIGHT / 2),
                scrollDelta = Offset(0f, delta),
                nativeEvent = preciseEvent,
            )
        }
    }

    /** Checks focused row [id] in the current frame and returns whether it belongs off-screen. */
    private fun ComposeUiTest.checkFocusedRow(screen: Screen, id: Int, frame: String): Boolean {
        val expected = expectedTop(screen, id)
        val actual = checkNotNull(topOrNull(id)) { "$screen $frame: the focused row is no longer placed" }
        val message = "$screen $frame: row $id belongs at $expected, but is drawn at $actual"
        val offTop = expected + ROW_HEIGHT <= 0f
        val offBottom = expected >= VIEWPORT_HEIGHT
        when {
            offTop -> assertTrue(actual + ROW_HEIGHT <= 1f, message)

            offBottom -> assertTrue(actual >= VIEWPORT_HEIGHT - 1f, message)

            // Only the padding still shows it; a staggered grid already parks it off-screen here.
            expected + ROW_HEIGHT <= PADDING -> assertTrue(actual <= expected + 1f, message)

            expected >= VIEWPORT_HEIGHT - PADDING -> assertTrue(actual >= expected - 1f, message)

            else -> assertTrue(abs(actual - expected) <= 1f, message)
        }
        return offTop || offBottom
    }

    /** Advances [count] frames, checks each, and returns how many had row [id] off-screen. */
    private fun ComposeUiTest.checkFrames(screen: Screen, id: Int, count: Int, step: String): Int =
        (0 until count).count { frame ->
            mainClock.advanceTimeByFrame()
            checkFocusedRow(screen, id, "$step frame $frame")
        }

    private fun ComposeUiTest.focusRow(id: Int) {
        onNodeWithTag("row-$id").performClick().assertIsFocused()
        waitForIdle()
        mainClock.autoAdvance = false
    }

    /**
     * Focuses row [id] with line [startLine] at the top, wheels it out of view and back. A negative
     * [step] scrolls up first, so the row leaves through the bottom.
     */
    private fun scrollOffAndBack(
        screen: Screen,
        framesPerNotch: Int,
        step: Float,
        id: Int = 0,
        startLine: Int = 0,
        afterFocus: () -> Unit = {},
    ) = runOnTestClock {
        render(screen)
        onNodeWithTag(SCREEN).performScrollToIndex(startLine * screen.lanes)
        waitForIdle()
        focusRow(id)
        val startTop = checkNotNull(topOrNull(id))
        afterFocus()

        val offScreenFrames = listOf(step, -step).sumOf { notch ->
            (0 until NOTCHES).sumOf {
                wheel(notch)
                checkFrames(screen, id, framesPerNotch, "notch $it of $notch")
            } + checkFrames(screen, id, SETTLE_FRAMES, "settling after $notch")
        }

        assertTrue(offScreenFrames > NOTCHES, "$screen: the focused row was off-screen for $offScreenFrames frames")
        assertEquals(startTop, topOrNull(id), "$screen: the focused row is back where it started")
    }

    /** Takes row 4 out of view in one step, and back again [framesBetween] frames later. */
    private fun jumpAndReverse(screen: Screen, framesBetween: Int) = runOnTestClock {
        render(screen)
        waitForIdle()
        focusRow(4)
        val step = "reversing after $framesBetween:"

        trackpad(JUMP)
        val offScreenFrames = checkFrames(screen, 4, framesBetween, "$step jump")
        trackpad(-JUMP)
        val framesAfter = checkFrames(screen, 4, SETTLE_FRAMES, "$step reverse")

        assertEquals(framesBetween, offScreenFrames, "$screen $step the jump took the row off-screen")
        assertEquals(0, framesAfter, "$screen $step the row came back")
    }

    private fun scrollToIndexAndBack(screen: Screen) = runOnTestClock {
        render(screen)
        waitForIdle()
        focusRow(0)

        onNodeWithTag(SCREEN).performScrollToIndex(20)
        val offScreenFrames = checkFrames(screen, 0, SETTLE_FRAMES, "to index 20")
        onNodeWithTag(SCREEN).performScrollToIndex(0)
        checkFrames(screen, 0, SETTLE_FRAMES, "to index 0")

        assertEquals(SETTLE_FRAMES, offScreenFrames, "$screen: the focused row was off-screen")
        assertEquals(PADDING, topOrNull(0), "$screen: the focused row is back at the top")
    }

    /** Removes row 0 while it is focused out of view, then checks a new row with its key slides. */
    private fun removedRowLeavesNoState(screen: Screen) = runOnTestClock {
        render(screen)
        waitForIdle()
        focusRow(0)
        mainClock.autoAdvance = true
        onNodeWithTag(SCREEN).performScrollToIndex(20)
        waitForIdle()

        items = items.drop(1)
        waitForIdle()
        assertEquals(null, topOrNull(0), "$screen: the removed row is gone")
        onNodeWithTag(SCREEN).performScrollToIndex(0)
        items = items.toMutableList().apply { add(2, Row(0)) }
        waitForIdle()

        assertSwappedRowSlides(screen)
    }

    private fun reorderAnimates(screen: Screen) = runOnTestClock {
        render(screen)
        waitForIdle()
        focusRow(2)
        assertSwappedRowSlides(screen)
    }

    /** Swaps the rows at 2 and 6 and checks that the first one slides to its new place. */
    private fun ComposeUiTest.assertSwappedRowSlides(screen: Screen) {
        val id = items[2].dataId.toInt()
        val from = checkNotNull(topOrNull(id))
        val to = checkNotNull(topOrNull(items[6].dataId.toInt()))
        mainClock.autoAdvance = false

        items = items.toMutableList().apply {
            this[2] = items[6]
            this[6] = items[2]
        }
        repeat(4) { mainClock.advanceTimeByFrame() }

        val moving = checkNotNull(topOrNull(id))
        assertTrue(moving > from && moving < to, "$screen: row $id is on its way from $from to $to, was $moving")

        mainClock.autoAdvance = true
        waitForIdle()
        assertEquals(to, topOrNull(id), "$screen: row $id settles in its new place")
    }

    /** With [focus], row 0 has focus and leaves the view during the counted frames. */
    private fun scrollFramesDoNotRecomposeRows(screen: Screen, focus: Boolean = false) = runOnTestClock {
        compositions.clear()
        render(screen)
        waitForIdle()
        if (focus) focusRow(0) else mainClock.autoAdvance = false
        val step = if (focus) 0.7f else 0.1f
        repeat(3) {
            wheel(step)
            mainClock.advanceTimeByFrame()
        }
        val before = compositions.filterKeys { topOrNull(it.toInt()) != null }
        val topBefore = checkNotNull(topOrNull(6))

        repeat(10) {
            wheel(step)
            mainClock.advanceTimeByFrame()
        }

        assertTrue(checkNotNull(topOrNull(6)) < topBefore, "$screen: the screen scrolled")
        assertEquals(before, compositions.filterKeys { it in before }, "$screen: compositions per row")
        if (focus) assertTrue(checkFocusedRow(screen, 0, "at the end"), "$screen: the focused row left the view")
    }

    @Test
    fun `timeouts run on the test clock`() = runOnTestClock {
        var timedOut = false
        setContent {
            LaunchedEffect(Unit) {
                withTimeoutOrNull(TIMEOUT_MS) { awaitCancellation() }
                timedOut = true
            }
        }

        mainClock.advanceTimeBy(TIMEOUT_MS)

        assertTrue(timedOut, "the timeout ended with the test clock, without waiting in real time")
    }

    @Test
    fun `a focused list row stays off-screen while the wheel turns every frame`() =
        scrollOffAndBack(Screen.LIST, framesPerNotch = 1, step = 1f)

    @Test
    fun `a focused grid cell stays off-screen while the wheel turns every frame`() =
        scrollOffAndBack(Screen.GRID, framesPerNotch = 1, step = 1f)

    @Test
    fun `a focused staggered grid cell stays off-screen while the wheel turns every frame`() =
        scrollOffAndBack(Screen.STAGGERED_GRID, framesPerNotch = 1, step = 1f)

    @Test
    fun `a focused list row stays off-screen when the scroll settles between notches`() =
        scrollOffAndBack(Screen.LIST, framesPerNotch = SETTLE_FRAMES, step = 3f)

    @Test
    fun `a focused grid cell stays off-screen when the scroll settles between notches`() =
        scrollOffAndBack(Screen.GRID, framesPerNotch = SETTLE_FRAMES, step = 3f)

    @Test
    fun `a focused staggered grid cell stays off-screen when the scroll settles between notches`() =
        scrollOffAndBack(Screen.STAGGERED_GRID, framesPerNotch = SETTLE_FRAMES, step = 3f)

    @Test
    fun `a list row still slides to its new place when the order changes`() = reorderAnimates(Screen.LIST)

    @Test
    fun `a grid cell still slides to its new place when the order changes`() = reorderAnimates(Screen.GRID)

    @Test
    fun `a staggered grid cell still slides to its new place when the order changes`() =
        reorderAnimates(Screen.STAGGERED_GRID)

    @Test
    fun `list scroll frames do not recompose the rows in view`() = scrollFramesDoNotRecomposeRows(Screen.LIST)

    @Test
    fun `grid scroll frames do not recompose the cells in view`() = scrollFramesDoNotRecomposeRows(Screen.GRID)

    @Test
    fun `staggered grid scroll frames do not recompose the cells in view`() =
        scrollFramesDoNotRecomposeRows(Screen.STAGGERED_GRID)

    @Test
    fun `scroll frames do not recompose a focused row that leaves the view or the rows around it`() =
        Screen.entries.forEach { scrollFramesDoNotRecomposeRows(it, focus = true) }

    @Test
    fun `a focused row stays in place when one step takes it out of view and the next brings it back`() =
        Screen.entries.forEach { screen ->
            listOf(1, 3, SETTLE_FRAMES).forEach { jumpAndReverse(screen, framesBetween = it) }
        }

    @Test
    fun `a focused row stays off-screen when the screen scrolls to an index`() =
        Screen.entries.forEach { scrollToIndexAndBack(it) }

    @Test
    fun `a focused row that leaves through the bottom stays off-screen`() = Screen.entries.forEach {
        scrollOffAndBack(it, SETTLE_FRAMES, step = -3f, id = 18 * it.lanes, startLine = 16)
    }

    @Test
    fun `a row removed while focused out of view leaves nothing behind for its key`() =
        Screen.entries.forEach { screen ->
            items = List(ROW_COUNT) { Row(it.toLong()) }
            removedRowLeavesNoState(screen)
        }

    @Test
    fun `a focused row stays off-screen when a sibling with the same modifier appears`() =
        Screen.entries.forEach {
            rowHasSibling = false
            scrollOffAndBack(it, SETTLE_FRAMES, step = 3f) { rowHasSibling = true }
        }

    private companion object {
        const val SCREEN = "screen"
        const val ROW_COUNT = 80
        const val ROW_HEIGHT = 50f
        const val VIEWPORT_HEIGHT = 400f
        const val PADDING = 16f
        const val JUMP = 60f
        const val NOTCHES = 12
        const val SETTLE_FRAMES = 40
        const val TIMEOUT_MS = 10_000L
    }
}
