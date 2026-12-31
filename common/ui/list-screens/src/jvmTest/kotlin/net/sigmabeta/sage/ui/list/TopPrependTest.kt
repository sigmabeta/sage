package net.sigmabeta.sage.ui.list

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
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performScrollToIndex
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
import net.sigmabeta.sage.list.ListStateActual
import net.sigmabeta.sage.list.PaginationType
import net.sigmabeta.sage.ui.composables.isPrepend
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

/**
 * Prepending rows to a non-paginated [ListScreen] or [GridScreen] that is scrolled exactly to the
 * top keeps the viewport at the top, so the new rows show and the old ones move down. Anywhere else,
 * the visible rows stay where they are. Rows are 40dp in a 400x800dp window; grid rows add 8dp of
 * spacing.
 */
@OptIn(ExperimentalTestApi::class)
class TopPrependTest {
    private class Row(override val dataId: Long) : ListModel() {
        override val columns = 1
    }

    private object NoSink : ActionSink {
        override fun sendAction(action: SageAction) = Unit
    }

    private var items by mutableStateOf<List<ListModel>>(rows(0, 50))

    private fun state(columnType: ColumnType, paginationType: PaginationType) = ListStateActual(
        columnType = columnType,
        listItems = items.toImmutableList(),
        paginationType = paginationType,
    )

    private fun ComposeUiTest.renderList(paginationType: PaginationType = PaginationType.None) = setContent {
        Box(Modifier.width(400.dp).height(800.dp)) {
            ListScreen(
                state = state(ColumnType.One, paginationType),
                actionSink = NoSink,
                showDebug = false,
                sideMargin = 0.dp,
                modifier = Modifier.testTag(SCREEN),
                itemContent = Cell,
            )
        }
    }

    private fun ComposeUiTest.renderGrid(paginationType: PaginationType = PaginationType.None) = setContent {
        Box(Modifier.width(400.dp).height(800.dp)) {
            GridScreen(
                state(ColumnType.Regular(200), paginationType),
                NoSink, false, 2, false, false, 0.dp, Modifier.testTag(SCREEN), itemContent = Cell,
            )
        }
    }

    private fun ComposeUiTest.renderStaggeredGrid() = setContent {
        Box(Modifier.width(400.dp).height(800.dp)) {
            GridScreen(
                state(ColumnType.Staggered(200, allowHorizScroller = false), PaginationType.None),
                NoSink, false, 2, true, false, 0.dp, Modifier.testTag(SCREEN), itemContent = Cell,
            )
        }
    }

    private fun ComposeUiTest.top(id: Long): Dp = onNodeWithTag("row-$id").getBoundsInRoot().top

    private fun ComposeUiTest.isPlaced(id: Long): Boolean =
        onAllNodesWithTag("row-$id").fetchSemanticsNodes().any { it.layoutInfo.isPlaced }

    private fun ComposeUiTest.prepend(vararg ids: Long) {
        items = ids.map { Row(it) } + items
        waitForIdle()
    }

    @Test
    fun `a list at the top shows prepended rows and moves the old first row down`() = runComposeUiTest {
        renderList()
        waitForIdle()
        val firstTop = top(0)

        prepend(100)

        onNodeWithTag("row-100").assertIsDisplayed()
        assertEquals(firstTop, top(100), "the new row takes the top slot")
        assertEquals(firstTop + 40.dp, top(0), "the old first row moves down one row")
    }

    @Test
    fun `a list scrolled away from the top keeps its visible row in place`() = runComposeUiTest {
        renderList()
        waitForIdle()
        onNodeWithTag(SCREEN).performScrollToIndex(5)
        waitForIdle()
        val visibleTop = top(5)

        prepend(100)

        assertEquals(visibleTop, top(5), "the row in view does not move")
        onNodeWithTag("row-100").assertDoesNotExist()
    }

    @Test
    fun `a list scrolled partway into its first row keeps its position`() = runComposeUiTest {
        renderList()
        waitForIdle()
        val restingTop = top(0)
        onNodeWithTag(SCREEN).performTouchInput {
            swipeUp(startY = centerY, endY = centerY - 40f, durationMillis = 2_000)
        }
        waitForIdle()
        val scrolledTop = top(0)
        assertNotEquals(restingTop, scrolledTop, "the swipe moved the list off the top")
        onNodeWithTag("row-0").assertIsDisplayed()

        prepend(100)

        assertEquals(scrolledTop, top(0), "the partly scrolled first row does not move")
    }

    @Test
    fun `a grid at the top shows prepended cells and moves the old first row down`() = runComposeUiTest {
        renderGrid()
        waitForIdle()
        val firstTop = top(0)

        prepend(100, 101)

        assertEquals(firstTop, top(100), "the new cells take the top row")
        assertEquals(firstTop, top(101))
        assertEquals(firstTop + 48.dp, top(0), "the old first row moves down one row and its spacing")
    }

    @Test
    fun `a grid scrolled away from the top keeps its visible cell in place`() = runComposeUiTest {
        renderGrid()
        waitForIdle()
        onNodeWithTag(SCREEN).performScrollToIndex(10)
        waitForIdle()
        val visibleTop = top(10)

        prepend(100, 101)

        assertEquals(visibleTop, top(10), "the cell in view does not move")
        onNodeWithTag("row-100").assertDoesNotExist()
    }

    @Test
    fun `a grid scrolled partway into its first row keeps its position`() = runComposeUiTest {
        renderGrid()
        waitForIdle()
        val restingTop = top(0)
        onNodeWithTag(SCREEN).performTouchInput {
            swipeUp(startY = centerY, endY = centerY - 40f, durationMillis = 2_000)
        }
        waitForIdle()
        val scrolledTop = top(0)
        assertNotEquals(restingTop, scrolledTop, "the swipe moved the grid off the top")
        onNodeWithTag("row-0").assertIsDisplayed()

        prepend(100, 101)

        assertEquals(scrolledTop, top(0), "the partly scrolled first row does not move")
    }

    @Test
    fun `a staggered grid at the top shows prepended cells and moves the old first row down`() = runComposeUiTest {
        renderStaggeredGrid()
        waitForIdle()
        val firstTop = top(0)

        prepend(100, 101)

        assertEquals(firstTop, top(100), "the new cells take the top row")
        assertEquals(firstTop, top(101))
        assertEquals(firstTop + 40.dp, top(0), "the old first row moves down one row")
    }

    @Test
    fun `a staggered grid scrolled away from the top keeps its visible cell in place`() = runComposeUiTest {
        renderStaggeredGrid()
        waitForIdle()
        onNodeWithTag(SCREEN).performScrollToIndex(10)
        waitForIdle()
        val visibleTop = top(10)

        prepend(100, 101)

        assertEquals(visibleTop, top(10), "the cell in view does not move")
        onNodeWithTag("row-100").assertDoesNotExist()
    }

    @Test
    fun `a staggered grid scrolled partway into its first row keeps its position`() = runComposeUiTest {
        renderStaggeredGrid()
        waitForIdle()
        val restingTop = top(0)
        onNodeWithTag(SCREEN).performTouchInput {
            swipeUp(startY = centerY, endY = centerY - 40f, durationMillis = 2_000)
        }
        waitForIdle()
        val scrolledTop = top(0)
        assertNotEquals(restingTop, scrolledTop, "the swipe moved the grid off the top")
        onNodeWithTag("row-0").assertIsDisplayed()

        prepend(100, 101)

        assertEquals(scrolledTop, top(0), "the partly scrolled first row does not move")
    }

    @Test
    fun `a paginated list at the top keeps the first row pinned when a previous page lands`() = runComposeUiTest {
        renderList(PaginationType.Standard(pageSize = 20))
        waitForIdle()
        val firstTop = top(0)

        prepend(100, 101, 102)

        assertEquals(firstTop, top(0), "pagination keeps the anchored row at the top")
        // The list may compose the rows above ahead of time. Without a place they are neither drawn nor given to
        // accessibility services.
        assertFalse(isPlaced(100), "the prepended row is out of view")

        onNodeWithTag(SCREEN).performScrollToIndex(0)
        waitForIdle()
        listOf(100L, 101L, 102L, 0L).forEachIndexed { index, id ->
            assertEquals(firstTop + 40.dp * index, top(id), "row $id after scrolling back up")
        }
    }

    @Test
    fun `a paginated grid at the top keeps the first row pinned when a previous page lands`() = runComposeUiTest {
        renderGrid(PaginationType.Standard(pageSize = 20))
        waitForIdle()
        val firstTop = top(0)

        prepend(100, 101)

        assertEquals(firstTop, top(0), "pagination keeps the anchored row at the top")
        assertTrue(top(100) < firstTop, "the prepended row sits above the pinned row")
    }

    @Test
    fun `only a moved first key counts as a prepend`() {
        assertTrue(isPrepend(listOf(1, 2), listOf(0, 1, 2)))
        assertTrue(isPrepend(listOf(1, 2), listOf(2, 1)), "a reorder moving the first key down counts")
        assertFalse(isPrepend(emptyList(), listOf(0, 1)), "a first population is not a prepend")
        assertFalse(isPrepend(listOf(1, 2), listOf(1, 2, 3)), "an append is not a prepend")
        assertFalse(isPrepend(listOf(1, 2), listOf(2)), "a removal is not a prepend")
        assertFalse(isPrepend(listOf(1, 2), listOf(1, 2)), "the same keys are not a prepend")
        assertFalse(isPrepend(listOf(1, 2), listOf(3, 4)), "a replacement is not a prepend")
    }

    private companion object {
        const val SCREEN = "screen"

        fun rows(from: Long, count: Int): List<ListModel> = (from until from + count).map { Row(it) }

        val Cell: @Composable (ListModel, ActionSink, Boolean, Modifier, PaddingValues) -> Unit =
            { model, _, _, modifier, _ ->
                Box(modifier.fillMaxWidth().height(40.dp).testTag("row-${model.dataId}"))
            }
    }
}
