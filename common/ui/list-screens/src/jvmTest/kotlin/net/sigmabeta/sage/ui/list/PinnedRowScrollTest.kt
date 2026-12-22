package net.sigmabeta.sage.ui.list

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.dp
import kotlinx.collections.immutable.toImmutableList
import net.sigmabeta.sage.appcomm.ActionSink
import net.sigmabeta.sage.appcomm.SageAction
import net.sigmabeta.sage.components.ListModel
import net.sigmabeta.sage.list.ColumnType
import net.sigmabeta.sage.list.ListStateActual
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * A focused row stays composed after it scrolls out of view. Scrolling must never slide it over the
 * rows that are in view, while a change of order still animates, for a focused row in view too.
 * Rows are 50dp in a 300x400dp window with 16dp of padding above the first; the regular grid adds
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
        }

    private fun ComposeUiTest.render(screen: Screen) = setContent {
        val modifier = Modifier.testTag(SCREEN)
        Box(Modifier.width(300.dp).height(VIEWPORT_HEIGHT.dp)) {
            if (screen == Screen.LIST) {
                val state = ListStateActual(columnType = ColumnType.One, listItems = items.toImmutableList())
                ListScreen(state, NoSink, false, 0.dp, modifier, cell)
            } else {
                val state = ListStateActual(columnType = ColumnType.Regular(150), listItems = items.toImmutableList())
                val staggered = screen == Screen.STAGGERED_GRID
                GridScreen(state, NoSink, false, screen.lanes, staggered, false, 0.dp, modifier, cell)
            }
        }
    }

    private fun ComposeUiTest.topOrNull(id: Int): Float? =
        onAllNodesWithTag("row-$id").fetchSemanticsNodes().singleOrNull()?.positionInRoot?.y

    /** Where row 0 belongs, worked out from an unfocused row that is in view. */
    private fun ComposeUiTest.expectedFocusedTop(screen: Screen): Float =
        (1 until ROW_COUNT).firstNotNullOf { id ->
            topOrNull(id)
                ?.takeIf { it > -ROW_HEIGHT && it < VIEWPORT_HEIGHT }
                ?.let { it - id / screen.lanes * screen.pitch }
        }

    private fun ComposeUiTest.wheel(notches: Float) =
        onNodeWithTag(SCREEN).performMouseInput {
            moveTo(center)
            scroll(notches)
        }

    /** Checks the current frame and returns whether row 0 belongs off-screen in it. */
    private fun ComposeUiTest.checkFocusedRow(screen: Screen, frame: String): Boolean {
        val expected = expectedFocusedTop(screen)
        val actual = checkNotNull(topOrNull(0)) { "$screen $frame: the focused row is no longer composed" }
        val offScreen = expected + ROW_HEIGHT <= 0f
        if (offScreen) {
            assertTrue(
                actual + ROW_HEIGHT <= 1f,
                "$screen $frame: the focused row belongs at $expected, off-screen, but is drawn at $actual",
            )
        } else if (expected + ROW_HEIGHT > TOP_PADDING) {
            assertTrue(abs(actual - expected) <= 1f, "$screen $frame: expected row 0 at $expected, was $actual")
        } else {
            // Only the padding still shows it; a staggered grid already parks it above the viewport here.
            assertTrue(actual <= expected + 1f, "$screen $frame: expected row 0 at or above $expected, was $actual")
        }
        return offScreen
    }

    private fun scrollOffAndBack(screen: Screen, framesPerNotch: Int, step: Float) = runComposeUiTest {
        render(screen)
        waitForIdle()
        onNodeWithTag("row-0").performClick().assertIsFocused()
        mainClock.autoAdvance = false

        var offScreenFrames = 0
        listOf(1f, -1f).forEach { direction ->
            repeat(NOTCHES) { notch ->
                wheel(direction * step)
                repeat(framesPerNotch) { frame ->
                    mainClock.advanceTimeByFrame()
                    if (checkFocusedRow(screen, "notch ${notch * direction} frame $frame")) offScreenFrames++
                }
            }
            repeat(SETTLE_FRAMES) { frame ->
                mainClock.advanceTimeByFrame()
                if (checkFocusedRow(screen, "settling $direction frame $frame")) offScreenFrames++
            }
        }

        assertTrue(offScreenFrames > NOTCHES, "$screen: the focused row was off-screen for $offScreenFrames frames")
        assertEquals(TOP_PADDING, topOrNull(0), "$screen: the focused row is back at the top")
    }

    private fun reorderAnimates(screen: Screen) = runComposeUiTest {
        render(screen)
        waitForIdle()
        onNodeWithTag("row-2").performClick().assertIsFocused()
        val from = checkNotNull(topOrNull(2))
        val to = checkNotNull(topOrNull(6))
        mainClock.autoAdvance = false

        items = items.toMutableList().apply {
            this[2] = items[6]
            this[6] = items[2]
        }
        repeat(4) { mainClock.advanceTimeByFrame() }

        val moving = checkNotNull(topOrNull(2))
        assertTrue(moving > from && moving < to, "$screen: row 2 is on its way from $from to $to, was $moving")

        mainClock.autoAdvance = true
        waitForIdle()
        assertEquals(to, topOrNull(2), "$screen: row 2 settles in its new place")
    }

    private fun scrollFramesDoNotRecomposeRows(screen: Screen) = runComposeUiTest {
        render(screen)
        waitForIdle()
        mainClock.autoAdvance = false
        repeat(3) {
            wheel(0.1f)
            mainClock.advanceTimeByFrame()
        }
        val before = compositions.toMap()
        val topBefore = checkNotNull(topOrNull(6))

        repeat(10) {
            wheel(0.1f)
            mainClock.advanceTimeByFrame()
        }

        assertTrue(checkNotNull(topOrNull(6)) < topBefore, "$screen: the screen scrolled")
        assertEquals(before, compositions.filterKeys { it in before }, "$screen: compositions per row")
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

    private companion object {
        const val SCREEN = "screen"
        const val ROW_COUNT = 40
        const val ROW_HEIGHT = 50f
        const val VIEWPORT_HEIGHT = 400f
        const val TOP_PADDING = 16f
        const val NOTCHES = 12
        const val SETTLE_FRAMES = 40
    }
}
