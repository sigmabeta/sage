package net.sigmabeta.sage.ui.list

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.test.v2.runSkikoComposeUiTest
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.collections.immutable.toImmutableList
import net.sigmabeta.sage.appcomm.ActionSink
import net.sigmabeta.sage.appcomm.SageAction
import net.sigmabeta.sage.components.ListModel
import net.sigmabeta.sage.list.ColumnType
import net.sigmabeta.sage.list.ListStateActual
import net.sigmabeta.sage.list.PaginationType
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

/**
 * A non-paginated list or regular-grid screen whose state sets `staysAtBottom`, scrolled exactly
 * to the bottom, stays at the bottom when its rows change. Anywhere else its visible rows stay in
 * place, and screens that ignore the flag keep their visible rows in place at the bottom too.
 * Rows are 40dp in a 400x800dp window with 16dp of padding above the first and below the last;
 * the regular grid adds 8dp of spacing, and the staggered grid's 32dp is horizontal spacing only.
 */
@OptIn(ExperimentalTestApi::class)
class StayAtBottomTest {
    private class Row(override val dataId: Long, val height: Dp = 40.dp) : ListModel() {
        override val columns = 1
    }

    private object NoSink : ActionSink {
        override fun sendAction(action: SageAction) = Unit
    }

    private fun runStayAtBottomTest(block: suspend ComposeUiTest.() -> Unit) =
        runSkikoComposeUiTest(size = Size(400f, 800f)) { block() }

    private var items by mutableStateOf<List<ListModel>>(rows(0, 50))

    private fun state(
        columnType: ColumnType,
        paginationType: PaginationType = PaginationType.None,
        staysAtBottom: Boolean = true,
    ) = ListStateActual(
        columnType = columnType,
        listItems = items.toImmutableList(),
        paginationType = paginationType,
        staysAtBottom = staysAtBottom,
    )

    private fun ComposeUiTest.renderList(
        paginationType: PaginationType = PaginationType.None,
        staysAtBottom: Boolean = true,
        bottomInset: Dp = 0.dp,
    ) = setContent {
        CompositionLocalProvider(LocalListBottomInset provides bottomInset) {
            Box(Modifier.width(400.dp).height(800.dp)) {
                val listState = state(ColumnType.One, paginationType, staysAtBottom)
                ListScreen(listState, NoSink, false, 0.dp, Modifier.testTag(SCREEN), itemContent = Cell)
            }
        }
    }

    private fun ComposeUiTest.renderGrid(
        paginationType: PaginationType = PaginationType.None,
        staysAtBottom: Boolean = true,
        bottomInset: Dp = 0.dp,
    ) = setContent {
        CompositionLocalProvider(LocalListBottomInset provides bottomInset) {
            Box(Modifier.width(400.dp).height(800.dp)) {
                val gridState = state(ColumnType.Regular(200), paginationType, staysAtBottom)
                GridScreen(
                    gridState,
                    NoSink, false, 2, false, false, 0.dp, Modifier.testTag(SCREEN), itemContent = Cell,
                )
            }
        }
    }

    private fun ComposeUiTest.renderStaggeredGrid() = setContent {
        Box(Modifier.width(400.dp).height(800.dp)) {
            val gridState = state(ColumnType.Staggered(200, allowHorizScroller = false))
            GridScreen(
                gridState,
                NoSink, false, 2, true, false, 0.dp, Modifier.testTag(SCREEN), itemContent = Cell,
            )
        }
    }

    private fun ComposeUiTest.top(id: Long): Dp = onNodeWithTag("row-$id").getBoundsInRoot().top

    private fun ComposeUiTest.bottom(id: Long): Dp = onNodeWithTag("row-$id").getBoundsInRoot().bottom

    private fun ComposeUiTest.scrollToBottom() {
        onNodeWithTag(SCREEN).performScrollToIndex(items.lastIndex)
        waitForIdle()
    }

    /** Scrolls past the index-scroll clamping to the true content end, including bottom padding. */
    private fun ComposeUiTest.scrollToEnd() {
        scrollToBottom()
        onNodeWithTag(SCREEN).performTouchInput {
            swipeUp(startY = centerY, endY = centerY - 80f, durationMillis = 2_000)
        }
        waitForIdle()
    }

    private fun ComposeUiTest.prepend(vararg ids: Long) {
        items = ids.map { Row(it) } + items
        waitForIdle()
    }

    private fun ComposeUiTest.append(vararg ids: Long) {
        items = items + ids.map { Row(it) }
        waitForIdle()
    }

    private fun ComposeUiTest.appendRows(newRows: List<ListModel>) {
        items = items + newRows
        waitForIdle()
    }

    private fun ComposeUiTest.scrollSlightlyOffBottom() {
        onNodeWithTag(SCREEN).performTouchInput {
            swipeDown(startY = centerY, endY = centerY + 40f, durationMillis = 2_000)
        }
        waitForIdle()
    }

    @Test
    fun `a list at the bottom stays at the bottom when a row is appended`() = runStayAtBottomTest {
        renderList()
        waitForIdle()
        scrollToBottom()
        val restingBottom = bottom(49)

        append(50)

        onNodeWithTag("row-50").assertIsDisplayed()
        assertEquals(restingBottom, bottom(50), "the new last row ends at the viewport bottom")
        assertEquals(restingBottom - 40.dp, top(50), "the new row takes the last row slot")
        assertEquals(restingBottom - 80.dp, top(49), "the old last row moves up one row")
    }

    @Test
    fun `a grid at the bottom stays at the bottom when a row is appended`() = runStayAtBottomTest {
        renderGrid()
        waitForIdle()
        scrollToBottom()
        val restingBottom = bottom(49)

        append(50, 51)

        onNodeWithTag("row-51").assertIsDisplayed()
        assertEquals(restingBottom, bottom(51), "the new last row ends at the viewport bottom")
        assertEquals(restingBottom, bottom(50), "both new cells share the last row")
        assertEquals(restingBottom - 40.dp, top(51), "the new row takes the last row slot")
    }

    @Test
    fun `a grid at the bottom stays at the bottom when a single cell starts a new row`() =
        runStayAtBottomTest {
            renderGrid()
            waitForIdle()
            scrollToBottom()
            val restingBottom = bottom(49)

            append(50)

            onNodeWithTag("row-50").assertIsDisplayed()
            assertEquals(restingBottom, bottom(50), "the new cell's bottom edge stays at the viewport bottom")
            assertEquals(restingBottom - 40.dp, top(50), "the new cell takes the first column of the new row")

            append(51)

            onNodeWithTag("row-51").assertIsDisplayed()
            assertEquals(restingBottom, bottom(50), "filling the new row keeps the bottom edge")
            assertEquals(restingBottom, bottom(51), "the second cell fills the same row at the bottom")
            assertEquals(restingBottom - 40.dp, top(51))
        }

    @Test
    fun `a grid at the bottom ends its taller new cell at the resting bottom edge`() = runStayAtBottomTest {
        renderGrid()
        waitForIdle()
        scrollToBottom()
        val restingBottom = bottom(49)

        appendRows(listOf(Row(50, height = 120.dp), Row(51, height = 40.dp)))

        onNodeWithTag("row-50").assertIsDisplayed()
        assertEquals(restingBottom, bottom(50), "the taller cell of the new row ends at the viewport bottom")
        assertEquals(restingBottom - 120.dp, top(50))
    }

    @Test
    fun `a list at the bottom stays at the bottom when a row is appended during a drag`() = runStayAtBottomTest {
        renderList()
        waitForIdle()
        scrollToBottom()
        val restingBottom = bottom(49)
        mainClock.autoAdvance = false

        onNodeWithTag(SCREEN).performTouchInput {
            down(center)
            moveBy(Offset(0f, -60f))
            moveBy(Offset(0f, -60f))
        }
        mainClock.advanceTimeByFrame()
        assertEquals(restingBottom, bottom(49), "dragging towards the end leaves the list at the bottom")

        items = items + Row(50)
        mainClock.advanceTimeByFrame()
        mainClock.advanceTimeByFrame()

        onNodeWithTag("row-50").assertIsDisplayed()
        assertEquals(restingBottom, bottom(50), "the appended row ends at the resting bottom")
        val topBefore = top(49)

        onNodeWithTag(SCREEN).performTouchInput {
            moveBy(Offset(0f, 40f))
            moveBy(Offset(0f, 40f))
        }
        mainClock.advanceTimeByFrame()
        mainClock.advanceTimeByFrame()
        assertTrue(top(49) > topBefore, "the same drag keeps scrolling after the append")
        onNodeWithTag(SCREEN).performTouchInput { up() }
        mainClock.autoAdvance = true
        waitForIdle()
    }

    @Test
    fun `a list at the bottom stays at the bottom when a row is appended during a fling`() = runStayAtBottomTest {
        renderList()
        waitForIdle()
        scrollToBottom()
        val restingBottom = bottom(49)
        mainClock.autoAdvance = false

        onNodeWithTag(SCREEN).performTouchInput {
            swipeUp(startY = centerY + 100f, endY = centerY - 100f, durationMillis = 80)
        }
        mainClock.advanceTimeByFrame()
        items = items + Row(50)
        mainClock.advanceTimeByFrame()
        mainClock.advanceTimeByFrame()
        mainClock.autoAdvance = true
        waitForIdle()

        onNodeWithTag("row-50").assertIsDisplayed()
        assertEquals(restingBottom, bottom(50), "the appended row ends at the bottom after the fling")
    }

    @Test
    fun `a list scrolled off the bottom during a drag does not follow an appended row`() = runStayAtBottomTest {
        renderList()
        waitForIdle()
        scrollToBottom()
        val restingTop = top(40)
        mainClock.autoAdvance = false

        onNodeWithTag(SCREEN).performTouchInput {
            down(center)
            moveBy(Offset(0f, 60f))
            moveBy(Offset(0f, 60f))
        }
        mainClock.advanceTimeByFrame()
        mainClock.advanceTimeByFrame()
        val draggedTop = top(40)
        assertNotEquals(restingTop, draggedTop, "the drag moved the list off the bottom")

        items = items + Row(50)
        mainClock.advanceTimeByFrame()
        mainClock.advanceTimeByFrame()

        assertEquals(draggedTop, top(40), "the visible row is not pulled down")
        onNodeWithTag(SCREEN).performTouchInput { up() }
        mainClock.autoAdvance = true
        waitForIdle()
    }

    @Test
    fun `a list at the bottom stays at the bottom when the last row is removed`() = runStayAtBottomTest {
        renderList()
        waitForIdle()
        scrollToBottom()
        val restingBottom = bottom(49)

        items = items.dropLast(1)
        waitForIdle()

        onNodeWithTag("row-49").assertDoesNotExist()
        onNodeWithTag("row-48").assertIsDisplayed()
        assertEquals(restingBottom, bottom(48), "the new last row ends at the viewport bottom")
        assertEquals(restingBottom - 40.dp, top(48))
    }

    @Test
    fun `a list at the bottom stays at the bottom when more than a viewport of rows is appended`() =
        runStayAtBottomTest {
            renderList()
            waitForIdle()
            scrollToBottom()
            val restingBottom = bottom(49)

            appendRows(rows(50, 30))

            onNodeWithTag("row-79").assertIsDisplayed()
            assertEquals(restingBottom, bottom(79), "the last row of the batch ends at the viewport bottom")
            assertEquals(restingBottom - 40.dp, top(79))
            assertEquals(restingBottom - 80.dp, top(78))
            onNodeWithTag("row-49").assertDoesNotExist()
        }

    @Test
    fun `a list at the bottom stays at the bottom when a row is inserted just above the last row`() =
        runStayAtBottomTest {
            renderList()
            waitForIdle()
            scrollToBottom()
            val restingBottom = bottom(49)

            items = items.dropLast(1) + Row(100) + items.last()
            waitForIdle()

            onNodeWithTag("row-100").assertIsDisplayed()
            assertEquals(restingBottom, bottom(49), "the last row keeps its bottom edge")
            assertEquals(restingBottom - 40.dp, top(49))
            assertEquals(restingBottom - 40.dp, bottom(100), "the inserted row sits directly above the last row")
            assertEquals(restingBottom - 80.dp, top(100))
        }

    @Test
    fun `a list at the bottom stays at the bottom when the last row grows with the same key`() =
        runStayAtBottomTest {
            renderList()
            waitForIdle()
            scrollToBottom()
            val restingBottom = bottom(49)

            items = items.dropLast(1) + Row(49, height = 200.dp)
            waitForIdle()

            assertEquals(restingBottom - 200.dp, top(49))
            assertEquals(restingBottom, bottom(49), "a taller last row still ends at the viewport bottom")

            items = items.dropLast(1) + Row(49, height = 1_200.dp)
            waitForIdle()

            onNodeWithTag("row-49").assertIsDisplayed()
            assertEquals(restingBottom, bottom(49), "a row taller than the viewport still ends at the bottom")
        }

    @Test
    fun `a list at the bottom shows the bottom edge of an appended row taller than the viewport`() =
        runStayAtBottomTest {
            renderList()
            waitForIdle()
            scrollToBottom()
            val restingBottom = bottom(49)

            appendRows(listOf(Row(50, height = 1_200.dp)))

            onNodeWithTag("row-50").assertIsDisplayed()
            assertEquals(restingBottom, bottom(50), "the tall row's bottom edge is visible at the viewport bottom")
        }

    @Test
    fun `a list scrolled slightly off the bottom keeps its visible rows in place when a row is appended`() =
        runStayAtBottomTest {
            renderList()
            waitForIdle()
            scrollToBottom()
            val restingTop = top(49)
            scrollSlightlyOffBottom()
            val offBottomTop = top(49)
            assertNotEquals(restingTop, offBottomTop, "the swipe moved the list off the bottom")
            val visibleTop = top(48)

            append(50)

            assertEquals(visibleTop, top(48), "the visible row does not move")
            assertEquals(offBottomTop, top(49), "the old last row does not move")
        }

    @Test
    fun `a grid scrolled slightly off the bottom keeps its visible cells in place when a row is appended`() =
        runStayAtBottomTest {
            renderGrid()
            waitForIdle()
            scrollToBottom()
            val restingTop = top(49)
            scrollSlightlyOffBottom()
            val offBottomTop = top(49)
            assertNotEquals(restingTop, offBottomTop, "the swipe moved the grid off the bottom")
            val visibleTop = top(48)

            append(50, 51)

            assertEquals(visibleTop, top(48), "the visible cell does not move")
            assertEquals(offBottomTop, top(49), "the old last cell does not move")
        }

    @Test
    fun `a list whose content fits the viewport stays at the top when it grows past the viewport`() =
        runStayAtBottomTest {
            items = rows(0, 10)
            renderList()
            waitForIdle()
            val firstTop = top(0)

            appendRows(rows(10, 30))

            onNodeWithTag("row-0").assertIsDisplayed()
            assertEquals(firstTop, top(0), "content that fit the viewport counts as at the top and stays there")
            assertEquals(firstTop + 40.dp, top(1))
        }

    @Test
    fun `a list at the bottom does not jump when its content is replaced with no key in common`() =
        runStayAtBottomTest {
            renderList()
            waitForIdle()
            scrollToBottom()

            items = rows(100, 60)
            waitForIdle()

            onNodeWithTag("row-140").assertIsDisplayed()
            onNodeWithTag("row-159").assertDoesNotExist()
        }

    @Test
    fun `a list at the top with staysAtBottom still shows a prepended row`() = runStayAtBottomTest {
        renderList()
        waitForIdle()
        val firstTop = top(0)

        prepend(100, 101)

        onNodeWithTag("row-100").assertIsDisplayed()
        assertEquals(firstTop, top(100), "the new rows take the top slots")
        assertEquals(firstTop + 40.dp, top(101))
        assertEquals(firstTop + 80.dp, top(0), "the old first row moves down")
    }

    @Test
    fun `a paginated list with staysAtBottom does not follow the bottom when a row is appended`() =
        runStayAtBottomTest {
            renderList(paginationType = PaginationType.Standard(pageSize = 20))
            waitForIdle()
            scrollToBottom()
            val restingTop = top(49)

            append(50)

            assertEquals(restingTop, top(49), "pagination ignores staysAtBottom and keeps visible rows in place")
        }

    @Test
    fun `a paginated grid with staysAtBottom does not follow the bottom when a row is appended`() =
        runStayAtBottomTest {
            renderGrid(paginationType = PaginationType.Standard(pageSize = 20))
            waitForIdle()
            scrollToBottom()
            val restingTop = top(49)

            append(50, 51)

            assertEquals(restingTop, top(49), "pagination ignores staysAtBottom and keeps visible cells in place")
        }

    @Test
    fun `a staggered grid with staysAtBottom keeps its visible cells in place when a cell is appended`() =
        runStayAtBottomTest {
            renderStaggeredGrid()
            waitForIdle()
            scrollToEnd()
            assertEquals(784.dp, bottom(49), "the staggered grid rests at 800 less 16dp of padding")
            val restingTop48 = top(48)
            val restingTop49 = top(49)

            append(50)

            assertEquals(restingTop48, top(48), "the staggered grid ignores the flag and keeps row 48 in place")
            assertEquals(restingTop49, top(49), "the staggered grid ignores the flag and keeps row 49 in place")
        }

    @Test
    fun `a grid without staysAtBottom keeps its visible cells in place when a row is appended at the bottom`() =
        runStayAtBottomTest {
            renderGrid(staysAtBottom = false)
            waitForIdle()
            scrollToBottom()
            val restingTop = top(49)

            append(50, 51)

            assertEquals(restingTop, top(48), "the visible cell stays where it was")
            assertEquals(restingTop, top(49), "the old last cell stays where it was")
        }

    @Test
    fun `a list without staysAtBottom keeps its visible rows in place when a row is appended at the bottom`() =
        runStayAtBottomTest {
            renderList(staysAtBottom = false)
            waitForIdle()
            scrollToBottom()
            val restingTop = top(49)

            append(50)

            assertEquals(restingTop, top(49), "the visible row stays where it was")
        }

    @Test
    fun `a list at the bottom with bottom content padding clamps the overscroll to the padded end`() =
        runStayAtBottomTest {
            renderList(bottomInset = 80.dp)
            waitForIdle()
            scrollToBottom()
            val restingBottom = bottom(49)

            appendRows(listOf(Row(50, height = 1_200.dp)))

            onNodeWithTag("row-50").assertIsDisplayed()
            assertEquals(restingBottom, bottom(50), "the tall row ends above the bottom content padding")
        }

    @Test
    fun `a grid at the bottom with bottom content padding clamps the overscroll to the padded end`() =
        runStayAtBottomTest {
            renderGrid(bottomInset = 80.dp)
            waitForIdle()
            scrollToBottom()
            val restingBottom = bottom(49)

            appendRows(listOf(Row(50, height = 1_200.dp), Row(51, height = 1_200.dp)))

            onNodeWithTag("row-51").assertIsDisplayed()
            assertEquals(restingBottom, bottom(51), "the tall row ends above the bottom content padding")
        }

    @Test
    fun `only a retained key counts as a continuing list`() {
        assertTrue(retainsAnyKey(listOf(1, 2), listOf(1, 2, 3)), "an append keeps keys")
        assertTrue(retainsAnyKey(listOf(1, 2), listOf(0, 1, 2)), "a prepend keeps keys")
        assertTrue(retainsAnyKey(listOf(1, 2), listOf(2)), "a removal keeps a surviving key")
        assertTrue(retainsAnyKey(listOf(1, 2), listOf(2, 3)), "a partial overlap counts")
        assertTrue(retainsAnyKey(listOf(1, 2), listOf(2, 1)), "a reorder keeps keys")
        assertTrue(retainsAnyKey(listOf(1, 2), listOf(1, 2)), "the same keys count")
        assertFalse(retainsAnyKey(emptyList(), listOf(1, 2)), "a first population has no previous key")
        assertFalse(retainsAnyKey(listOf(1, 2), emptyList()), "an emptied list shares no key")
        assertFalse(retainsAnyKey(listOf(1, 2), listOf(3, 4)), "a replacement shares no key")
    }

    private companion object {
        const val SCREEN = "screen"

        fun rows(from: Long, count: Int): List<ListModel> = (from until from + count).map { Row(it) }

        val Cell: @Composable (ListModel, ActionSink, Boolean, Modifier, PaddingValues) -> Unit =
            { model, _, _, modifier, _ ->
                val row = model as Row
                Box(modifier.fillMaxWidth().height(row.height).testTag("row-${model.dataId}"))
            }
    }
}
