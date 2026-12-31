package net.sigmabeta.sage.ui.list

import androidx.compose.foundation.layout.Box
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
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.collections.immutable.toImmutableList
import net.sigmabeta.sage.appcomm.ActionSink
import net.sigmabeta.sage.appcomm.SageAction
import net.sigmabeta.sage.components.ListModel
import net.sigmabeta.sage.list.ColumnType
import net.sigmabeta.sage.list.ListScrollRequest
import net.sigmabeta.sage.list.ListStateActual
import net.sigmabeta.sage.list.WidthClass
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * A list or grid screen carrying a [ListScrollRequest] scrolls to the row with the requested
 * `dataId`, optionally only when it is hidden, and reports the request handled once. Rows are 40dp
 * in a 400x768dp window with 16dp of padding above the first and below the last; grid rows add 8dp
 * of spacing.
 */
@OptIn(ExperimentalTestApi::class)
class ScrollToRowTest {
    private class Row(override val dataId: Long) : ListModel() {
        override val columns = 1
    }

    private object NoSink : ActionSink {
        override fun sendAction(action: SageAction) = Unit
    }

    private var items by mutableStateOf<List<ListModel>>(rows(0, 50))
    private var request by mutableStateOf<ListScrollRequest?>(null)
    private val handled = mutableListOf<ListScrollRequest>()

    private fun rows(from: Long, count: Int): List<ListModel> =
        (from until from + count).map { Row(it) }

    private fun state(columnType: ColumnType = ColumnType.One) = ListStateActual(
        columnType = columnType,
        listItems = items.toImmutableList(),
    )

    private fun ComposeUiTest.renderList() = setContent {
        Box(Modifier.width(400.dp).height(768.dp)) {
            ListScreen(
                state = state(),
                actionSink = NoSink,
                showDebug = false,
                sideMargin = 0.dp,
                modifier = Modifier.testTag(SCREEN),
                scrollRequest = request,
                onScrollRequestHandled = { handled += it },
            ) { model, _, _, modifier, _ -> Cell(model, modifier) }
        }
    }

    private fun ComposeUiTest.renderGrid(staggered: Boolean) = setContent {
        Box(Modifier.width(400.dp).height(768.dp)) {
            val columnType = if (staggered) {
                ColumnType.Staggered(200, allowHorizScroller = false)
            } else {
                ColumnType.Regular(200)
            }
            GridScreen(
                state = state(columnType),
                actionSink = NoSink,
                showDebug = false,
                numberOfColumns = 2,
                staggered = staggered,
                allowHorizScroller = false,
                sideMargin = 0.dp,
                modifier = Modifier.testTag(SCREEN),
                scrollRequest = request,
                onScrollRequestHandled = { handled += it },
            ) { model, _, _, modifier, _ -> Cell(model, modifier) }
        }
    }

    private fun ComposeUiTest.renderAdaptiveGrid() = setContent {
        Box(Modifier.width(900.dp).height(768.dp)) {
            AdaptiveListScreen(
                state = state(ColumnType.Regular(300)),
                actionSink = NoSink,
                showDebug = false,
                widthClass = WidthClass.MEDIUM,
                sideMargin = 0.dp,
                modifier = Modifier.testTag(SCREEN),
                scrollRequest = request,
                onScrollRequestHandled = { handled += it },
            ) { model, _, _, modifier, _ -> Cell(model, modifier) }
        }
    }

    private fun ComposeUiTest.top(id: Long): Dp = onNodeWithTag("row-$id").getBoundsInRoot().top

    private fun ComposeUiTest.bottom(id: Long): Dp = onNodeWithTag("row-$id").getBoundsInRoot().bottom

    private fun ComposeUiTest.send(target: Long, onlyIfHidden: Boolean = false) {
        val newRequest = ListScrollRequest(dataId = target, onlyIfHidden = onlyIfHidden)
        request = newRequest
        waitForIdle()
    }

    @Test
    fun `a list scrolls a row to the top`() = runComposeUiTest {
        renderList()
        waitForIdle()
        val restingTop = top(0)

        send(20)

        onNodeWithTag("row-20").assertIsDisplayed()
        assertEquals(restingTop, top(20), "the requested row sits where the first row rests")
        assertEquals(listOf(request), handled, "the caller is told the request was handled")
    }

    @Test
    fun `onlyIfHidden leaves an already visible row where it is`() = runComposeUiTest {
        renderList()
        waitForIdle()
        val restingTop = top(0)
        val rowTop = top(3)

        send(3, onlyIfHidden = true)

        assertEquals(restingTop, top(0), "the list did not move")
        assertEquals(rowTop, top(3), "the visible row stayed put")
        assertEquals(listOf(request), handled)
    }

    @Test
    fun `a partly hidden row is scrolled to the top when onlyIfHidden is set`() = runComposeUiTest {
        renderList()
        waitForIdle()
        onNodeWithTag(SCREEN).performTouchInput {
            swipeUp(startY = centerY, endY = centerY - 20f, durationMillis = 1_000)
        }
        waitForIdle()
        val restingTop = top(0)
        assertTrue(restingTop < 16.dp, "the list moved slightly off its top")

        send(19, onlyIfHidden = true)

        assertEquals(16.dp, top(19), "the partly hidden row moved to the top")
    }

    @Test
    fun `the last row goes as far up as the content allows`() = runComposeUiTest {
        renderList()
        waitForIdle()
        val restingTop = top(0)

        send(49)

        onNodeWithTag("row-49").assertIsDisplayed()
        assertTrue(top(49) > restingTop, "the content cannot scroll far enough to put the last row on top")
        assertEquals(752.dp, bottom(49), "the last row ends above the bottom padding")
    }

    @Test
    fun `an unknown id waits without moving the list`() = runComposeUiTest {
        renderList()
        waitForIdle()
        val restingTop = top(0)

        send(999)

        assertEquals(restingTop, top(0), "the list did not move")
        assertTrue(handled.isEmpty(), "the request was not carried out")
        assertFalse(checkNotNull(request).handled)
    }

    @Test
    fun `a grid scrolls a cell to the top`() = runComposeUiTest {
        renderGrid(staggered = false)
        waitForIdle()
        val restingTop = top(0)

        send(6)

        assertEquals(restingTop, top(6), "the requested cell sits where the first cell rests")
        assertEquals(restingTop, top(7), "its row shares the top edge")
        assertEquals(listOf(request), handled)
    }

    @Test
    fun `a staggered grid scrolls a cell to the top`() = runComposeUiTest {
        renderGrid(staggered = true)
        waitForIdle()
        val restingTop = top(0)

        send(6)

        assertEquals(restingTop, top(6), "the requested cell sits where the first cell rests")
        assertEquals(listOf(request), handled)
    }

    @Test
    fun `onlyIfHidden leaves a visible grid cell where it is`() = runComposeUiTest {
        renderGrid(staggered = false)
        waitForIdle()
        val restingTop = top(0)
        val cellTop = top(3)

        send(3, onlyIfHidden = true)

        assertEquals(restingTop, top(0), "the grid did not move")
        assertEquals(cellTop, top(3), "the visible cell stayed put")
        assertEquals(listOf(request), handled)
    }

    @Test
    fun `AdaptiveListScreen forwards the request to the grid it picks`() = runComposeUiTest {
        renderAdaptiveGrid()
        waitForIdle()
        val restingTop = top(0)

        send(3)

        assertEquals(restingTop, top(3), "the adaptive grid scrolled to the cell")
        assertEquals(listOf(request), handled)
    }

    private companion object {
        const val SCREEN = "screen"

        @Composable
        fun Cell(model: ListModel, modifier: Modifier) {
            Box(
                modifier
                    .fillMaxWidth()
                    .height(40.dp)
                    .testTag("row-${model.dataId}"),
            )
        }
    }
}
