package net.sigmabeta.sage.ui.list

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.LocalSaveableStateRegistry
import androidx.compose.runtime.saveable.SaveableStateRegistry
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.dp
import kotlinx.collections.immutable.toImmutableList
import net.sigmabeta.sage.appcomm.ActionSink
import net.sigmabeta.sage.appcomm.SageAction
import net.sigmabeta.sage.components.ErrorStateListModel
import net.sigmabeta.sage.components.ListModel
import net.sigmabeta.sage.components.LoadingItemListModel
import net.sigmabeta.sage.components.LoadingType
import net.sigmabeta.sage.list.ColumnType
import net.sigmabeta.sage.list.ListScrollRequest
import net.sigmabeta.sage.list.ListStateActual
import net.sigmabeta.sage.list.WidthClass
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@OptIn(ExperimentalTestApi::class)
class ListScrollPositionTest {
    private class Row(override val dataId: Long) : ListModel() {
        override val columns = 1
    }

    /** A list that never gets past its top, and records what it was asked for. */
    private class ShortLazyState : ListScrollPositionLazyState {
        val requests = mutableListOf<Pair<Int, Int>>()
        override val isScrollInProgress = false
        override val firstVisibleItemIndex = 0
        override val firstVisibleItemScrollOffset = 0

        override fun isShowing(index: Int, offset: Int) = index == 0 && offset == 0

        override fun requestScrollToItem(index: Int, offset: Int) {
            requests += index to offset
        }
    }

    private object NoSink : ActionSink {
        override fun sendAction(action: SageAction) = Unit
    }

    private class SaveRestoreHost {
        var saved: Map<String, List<Any?>>? = null
        var registry: SaveableStateRegistry? = null
        var shown by mutableStateOf(true)

        @Composable
        fun Host(content: @Composable () -> Unit) {
            if (!shown) return
            val restored = remember { SaveableStateRegistry(saved) { true } }
            registry = restored
            CompositionLocalProvider(LocalSaveableStateRegistry provides restored, content)
        }
    }

    private val items = (0L until 50L).map(::Row).toImmutableList()
    private val gridItems = (0L until 100L).map(::Row).toImmutableList()
    private val state = ListStateActual(listItems = items)

    private fun ComposeUiTest.renderList(
        position: ListScrollPosition?,
        request: ListScrollRequest? = null,
        onHandled: (ListScrollRequest) -> Unit = {},
    ) = setContent {
        Box(Modifier.width(400.dp).height(768.dp)) {
            ListScreen(
                state = state,
                actionSink = NoSink,
                showDebug = false,
                sideMargin = 0.dp,
                modifier = Modifier.testTag("list"),
                scrollRequest = request,
                onScrollRequestHandled = onHandled,
                scrollPosition = position,
            ) { model, _, _, modifier, _ -> Cell(model, modifier, clickable = true) }
        }
    }

    /** A list, or with [grid] a two-column grid, [height] dp tall and showing [rows]. Rows are 40 dp tall. */
    @Composable
    private fun Rows(
        rows: List<ListModel>,
        position: ListScrollPosition,
        grid: Boolean,
        prefix: String = "row",
        height: Int = 400,
        staysAtBottom: Boolean = false,
        request: ListScrollRequest? = null,
        onHandled: (ListScrollRequest) -> Unit = {},
    ) {
        Box(Modifier.width(400.dp).height(height.dp)) {
            AdaptiveListScreen(
                state = ListStateActual(
                    columnType = if (grid) ColumnType.Regular(200) else ColumnType.One,
                    listItems = rows.toImmutableList(),
                    staysAtBottom = staysAtBottom,
                ),
                actionSink = NoSink,
                showDebug = false,
                widthClass = WidthClass.COMPACT,
                sideMargin = 0.dp,
                modifier = Modifier.testTag("$prefix-list"),
                scrollRequest = request,
                onScrollRequestHandled = onHandled,
                scrollPosition = position,
            ) { model, _, _, modifier, _ -> Cell(model, modifier, false, prefix) }
        }
    }

    private fun rows(count: Int): List<ListModel> = (0L until count).map(::Row)

    private fun loadingRows(count: Int): List<ListModel> =
        (0 until count).map { LoadingItemListModel(LoadingType.COVER, "load", it) }

    private fun errorRow(): List<ListModel> =
        listOf(ErrorStateListModel("load", "Could not load", IllegalStateException("failed")))

    private fun forListAndGrid(test: ComposeUiTest.(grid: Boolean) -> Unit) =
        listOf(false, true).forEach { grid -> runComposeUiTest { test(grid) } }

    private fun ListScrollPosition.place() = firstVisibleItemIndex to firstVisibleItemScrollOffset

    private fun ComposeUiTest.assertRowAt(id: Int, offset: Int, message: String) {
        assertTrue(existsTag("row-$id"), "row $id is not shown: $message")
        val top = onNodeWithTag("row-$id").fetchSemanticsNode().positionInRoot.y
        assertEquals(TOP_PADDING - offset, top, message)
    }

    /** Shows [short], which cannot reach the held place, then 100 rows, which can. */
    private fun assertKeepsHeldPlace(index: Int, offset: Int, short: List<ListModel>) = forListAndGrid { grid ->
        val position = ListScrollPosition(index, offset)
        var current by mutableStateOf(short)
        setContent { Rows(current, position, grid) }
        waitForIdle()
        assertEquals(index to offset, position.place(), "grid $grid: the short rows overwrote the place")

        mainClock.autoAdvance = false
        runOnIdle { current = rows(100) }
        mainClock.advanceTimeByFrame()
        assertRowAt(index, offset, "grid $grid: first frame with enough rows")
        mainClock.autoAdvance = true
        waitForIdle()
        assertRowAt(index, offset, "grid $grid: settled")
        assertEquals(index to offset, position.place())

        onNodeWithTag("row-list").performScrollToIndex(50)
        waitForIdle()
        assertEquals(50 to 0, position.place(), "grid $grid: later scrolls are written")
    }

    private fun ComposeUiTest.top(id: Long): Float =
        onNodeWithTag("row-$id").fetchSemanticsNode().boundsInRoot.top

    private fun ComposeUiTest.exists(id: Long): Boolean = existsTag("row-$id")

    private fun ComposeUiTest.existsTag(tag: String): Boolean =
        onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty()

    @Test
    fun `ownership returns to the earlier list when the latest leaves`() {
        val position = ListScrollPosition()
        val first = position.claim()
        position.finishWaiting(first)
        position.write(first, 5, 0)
        assertEquals(5, position.firstVisibleItemIndex)

        val second = position.claim()
        position.finishWaiting(second)
        position.write(first, 9, 0)
        assertEquals(5, position.firstVisibleItemIndex, "the earlier list does not write")
        position.write(second, 7, 0)
        assertEquals(7, position.firstVisibleItemIndex)

        position.release(second)
        position.write(first, 11, 0)
        assertEquals(11, position.firstVisibleItemIndex, "the earlier list writes again")
    }

    @Test
    fun `ownership returns to the previous list in order of arrival`() {
        val position = ListScrollPosition()
        val first = position.claim()
        val second = position.claim()
        val third = position.claim()
        listOf(first, second, third).forEach(position::finishWaiting)

        position.release(third)
        position.write(second, 4, 0)
        assertEquals(4, position.firstVisibleItemIndex, "the second owns it again")
        position.write(first, 9, 0)
        assertEquals(4, position.firstVisibleItemIndex)

        position.release(second)
        position.write(first, 10, 0)
        assertEquals(10, position.firstVisibleItemIndex)
    }

    @Test
    fun `a list with a holder starts at the holder's position on its first frame`() = runComposeUiTest {
        val position = ListScrollPosition(initialFirstVisibleItemIndex = 10)
        mainClock.autoAdvance = false
        renderList(position)
        mainClock.advanceTimeByFrame()

        assertTrue(exists(10), "row 10 is laid out on the first frame")
        assertTrue(!exists(0), "row 0 was never shown")
        mainClock.autoAdvance = true
        waitForIdle()
        assertTrue(!exists(0), "row 0 is still not shown")
        onNodeWithTag("row-10").assertIsDisplayed()
    }

    @Test
    fun `a list writes its position to the holder as it scrolls`() = runComposeUiTest {
        val position = ListScrollPosition()
        renderList(position)
        waitForIdle()

        onNodeWithTag("list").performScrollToIndex(12)
        waitForIdle()

        assertEquals(12, position.firstVisibleItemIndex)
        assertEquals(0, position.firstVisibleItemScrollOffset)
    }

    @Test
    fun `a list clamps a holder index past its last row without overwriting it`() = runComposeUiTest {
        val shortItems = (0L until 5L).map(::Row).toImmutableList()
        val position = ListScrollPosition(initialFirstVisibleItemIndex = 100)
        setContent {
            Box(Modifier.width(400.dp).height(768.dp)) {
                ListScreen(
                    state = ListStateActual(listItems = shortItems),
                    actionSink = NoSink,
                    showDebug = false,
                    sideMargin = 0.dp,
                    modifier = Modifier.testTag("list"),
                    scrollPosition = position,
                ) { model, _, _, modifier, _ -> Cell(model, modifier, clickable = false) }
            }
        }
        waitForIdle()

        onNodeWithTag("row-4").assertIsDisplayed()
        assertEquals(100, position.firstVisibleItemIndex)
    }

    @Test
    fun `loading rows keep the held place and the list goes there when enough rows arrive`() =
        runComposeUiTest {
            val position = ListScrollPosition(initialFirstVisibleItemIndex = 30)
            val loading = (0 until 5).map { LoadingItemListModel(LoadingType.COVER, "load", it) }
            var current: List<ListModel> by mutableStateOf(loading)
            setContent {
                Box(Modifier.width(400.dp).height(768.dp)) {
                    ListScreen(
                        state = ListStateActual(listItems = current.toImmutableList()),
                        actionSink = NoSink,
                        showDebug = false,
                        sideMargin = 0.dp,
                        modifier = Modifier.testTag("list"),
                        scrollPosition = position,
                    ) { model, _, _, modifier, _ -> Cell(model, modifier, clickable = false) }
                }
            }
            waitForIdle()
            assertEquals(30, position.firstVisibleItemIndex)

            val full = (0L until 50L).map(::Row)
            mainClock.autoAdvance = false
            runOnIdle { current = full }
            mainClock.advanceTimeByFrame()

            assertTrue(exists(30), "row 30 is shown on the first frame with the full rows")
            assertTrue(!exists(0), "row 0 was never shown")
            mainClock.autoAdvance = true
            waitForIdle()
            assertEquals(30, position.firstVisibleItemIndex)
        }

    @Test
    fun `an error row keeps the held place and the list goes there when enough rows arrive`() =
        runComposeUiTest {
            val position = ListScrollPosition(initialFirstVisibleItemIndex = 30)
            val error = listOf<ListModel>(
                ErrorStateListModel("load", "Could not load", IllegalStateException("failed")),
            )
            var current: List<ListModel> by mutableStateOf(error)
            setContent {
                Box(Modifier.width(400.dp).height(768.dp)) {
                    ListScreen(
                        state = ListStateActual(listItems = current.toImmutableList()),
                        actionSink = NoSink,
                        showDebug = false,
                        sideMargin = 0.dp,
                        modifier = Modifier.testTag("list"),
                        scrollPosition = position,
                    ) { model, _, _, modifier, _ -> Cell(model, modifier, clickable = false) }
                }
            }
            waitForIdle()
            assertEquals(30, position.firstVisibleItemIndex)

            val full = (0L until 50L).map(::Row)
            mainClock.autoAdvance = false
            runOnIdle { current = full }
            mainClock.advanceTimeByFrame()

            assertTrue(exists(30), "row 30 is shown on the first frame with the full rows")
            assertTrue(!exists(0), "row 0 was never shown")
            mainClock.autoAdvance = true
            waitForIdle()
            assertEquals(30, position.firstVisibleItemIndex)
        }

    @Test
    fun `a user scroll while waiting wins`() = runComposeUiTest {
        val position = ListScrollPosition(initialFirstVisibleItemIndex = 30)
        val shortPage = (0L until 20L).map(::Row)
        var current: List<ListModel> by mutableStateOf(shortPage)
        setContent {
            Box(Modifier.width(400.dp).height(400.dp)) {
                ListScreen(
                    state = ListStateActual(listItems = current.toImmutableList()),
                    actionSink = NoSink,
                    showDebug = false,
                    sideMargin = 0.dp,
                    modifier = Modifier.testTag("list"),
                    scrollPosition = position,
                ) { model, _, _, modifier, _ -> Cell(model, modifier, clickable = true) }
            }
        }
        waitForIdle()
        assertEquals(30, position.firstVisibleItemIndex)

        onNodeWithTag("list").performTouchInput { swipeDown() }
        waitForIdle()
        val scrolled = position.firstVisibleItemIndex
        assertTrue(scrolled < 30, "the user scrolled to $scrolled")

        val full = (0L until 50L).map(::Row)
        runOnIdle { current = full }
        waitForIdle()

        assertEquals(scrolled, position.firstVisibleItemIndex, "the list did not jump to the held place")
    }

    @Test
    fun `popping back during loading leaves the other list at its held place`() = runComposeUiTest {
        val position = ListScrollPosition(initialFirstVisibleItemIndex = 30)
        val loading = (0 until 5).map { LoadingItemListModel(LoadingType.COVER, "load", it) }
            .toImmutableList()
        var rootShown by mutableStateOf(true)
        setContent {
            Box(Modifier.width(400.dp).height(768.dp)) {
                if (rootShown) {
                    ListScreen(
                        state = state,
                        actionSink = NoSink,
                        showDebug = false,
                        sideMargin = 0.dp,
                        modifier = Modifier.testTag("root-list"),
                        scrollPosition = position,
                    ) { model, _, _, modifier, _ -> Cell(model, modifier, false, "root") }
                } else {
                    ListScreen(
                        state = ListStateActual(listItems = loading),
                        actionSink = NoSink,
                        showDebug = false,
                        sideMargin = 0.dp,
                        modifier = Modifier.testTag("detail-list"),
                        scrollPosition = position,
                    ) { model, _, _, modifier, _ -> Cell(model, modifier, false, "detail") }
                }
            }
        }
        waitForIdle()
        assertTrue(existsTag("root-row-30"))
        assertEquals(30, position.firstVisibleItemIndex)

        runOnIdle { rootShown = false }
        waitForIdle()
        assertEquals(30, position.firstVisibleItemIndex, "the loading list kept the held place")

        runOnIdle { rootShown = true }
        waitForIdle()
        assertTrue(existsTag("root-row-30"))
        assertEquals(30, position.firstVisibleItemIndex)
    }

    @Test
    fun `loading rows that outnumber the held index keep the place`() =
        assertKeepsHeldPlace(index = 4, offset = 0, short = loadingRows(6))

    @Test
    fun `a single loading row keeps an offset into the first row`() =
        assertKeepsHeldPlace(index = 0, offset = 15, short = loadingRows(1))

    @Test
    fun `an error row keeps an offset into the first row`() =
        assertKeepsHeldPlace(index = 0, offset = 15, short = errorRow())

    @Test
    fun `a short page that holds the row but cannot scroll to it keeps the place`() =
        assertKeepsHeldPlace(index = 30, offset = 10, short = rows(34))

    @Test
    fun `an empty list keeps the place`() =
        assertKeepsHeldPlace(index = 30, offset = 10, short = emptyList())

    @Test
    fun `rows that stay too few keep the place through every change`() = forListAndGrid { grid ->
        val position = ListScrollPosition(30, 10)
        var current by mutableStateOf(loadingRows(5))
        setContent { Rows(current, position, grid) }
        waitForIdle()
        listOf(rows(8), rows(32), errorRow(), rows(34)).forEach { short ->
            runOnIdle { current = short }
            waitForIdle()
            assertEquals(30 to 10, position.place(), "grid $grid: after ${short.size} rows")
        }
    }

    @Test
    fun `a waiting list asks for its place once per change of rows`() = runComposeUiTest {
        val position = ListScrollPosition(30, 10)
        val scrollState = ShortLazyState()
        var current by mutableStateOf(rows(5))
        var recompositions by mutableStateOf(0)
        setContent {
            val owner = rememberListScrollPositionOwner(position)
            Box(Modifier.testTag("pass-$recompositions").endWaitWhenShown(position, owner, scrollState))
            ListScrollPositionEffect(position, owner, scrollState, current)
        }
        waitForIdle()
        assertEquals(emptyList(), scrollState.requests, "the list starts at the place by itself")

        runOnIdle { current = rows(8) }
        waitForIdle()
        repeat(5) {
            runOnIdle { recompositions++ }
            waitForIdle()
        }
        assertEquals(listOf(30 to 10), scrollState.requests)
        assertEquals(30 to 10, position.place())
    }

    @Test
    fun `popping back while few rows are loading leaves the other list in place`() = forListAndGrid { grid ->
        val position = ListScrollPosition(4, 10)
        var rootShown by mutableStateOf(true)
        setContent {
            if (rootShown) Rows(rows(50), position, grid) else Rows(loadingRows(6), position, grid, "detail")
        }
        waitForIdle()
        assertRowAt(4, 10, "grid $grid: at first")

        runOnIdle { rootShown = false }
        waitForIdle()
        runOnIdle { rootShown = true }
        waitForIdle()
        assertRowAt(4, 10, "grid $grid: after the pop")
        assertEquals(4 to 10, position.place())
    }

    @Test
    fun `a waiting request wins over the held place when its row arrives`() = forListAndGrid { grid ->
        val position = ListScrollPosition(30, 10)
        var current by mutableStateOf(loadingRows(5))
        val request = ListScrollRequest(dataId = 12)
        val handled = mutableListOf<ListScrollRequest>()
        setContent { Rows(current, position, grid, request = request, onHandled = handled::add) }
        waitForIdle()

        runOnIdle { current = rows(100) }
        waitForIdle()
        assertRowAt(12, 0, "grid $grid")
        assertEquals(12 to 0, position.place())
        assertEquals(listOf(request), handled)

        runOnIdle { current = rows(101) }
        waitForIdle()
        assertEquals(12 to 0, position.place(), "grid $grid: the held place came back")
    }

    @Test
    fun `a request that leaves the clamped rows where they are ends the wait`() = forListAndGrid { grid ->
        val position = ListScrollPosition(30, 10)
        var request by mutableStateOf<ListScrollRequest?>(null)
        setContent { Rows(rows(5), position, grid, request = request) }
        waitForIdle()
        assertEquals(30 to 10, position.place())

        runOnIdle { request = ListScrollRequest(dataId = 0) }
        waitForIdle()
        assertEquals(0 to 0, position.place(), "grid $grid: the place the request chose is written")
    }

    @Test
    fun `the held place wins over staying at the bottom while rows load`() = forListAndGrid { grid ->
        val position = ListScrollPosition(30, 10)
        var current by mutableStateOf(rows(34))
        setContent { Rows(current, position, grid, staysAtBottom = true) }
        waitForIdle()

        runOnIdle { current = rows(100) }
        waitForIdle()
        assertRowAt(30, 10, "grid $grid")
    }

    @Test
    fun `a grid takes a held row inside a line as shown with its line`() = runComposeUiTest {
        val position = ListScrollPosition(31, 10)
        var current by mutableStateOf(loadingRows(5))
        setContent { Rows(current, position, grid = true) }
        waitForIdle()
        assertEquals(31 to 10, position.place())

        runOnIdle { current = rows(100) }
        waitForIdle()
        assertRowAt(31, 10, "the held cell's line is at the top")
        onNodeWithTag("row-list").performScrollToIndex(50)
        waitForIdle()
        assertEquals(50 to 0, position.place(), "later scrolls are written")
    }

    @Test
    fun `a holder wins over a screen's saved position`() = runComposeUiTest {
        val host = SaveRestoreHost()
        var position by mutableStateOf<ListScrollPosition?>(null)
        setContent {
            host.Host {
                Box(Modifier.width(400.dp).height(768.dp)) {
                    ListScreen(
                        state = state,
                        actionSink = NoSink,
                        showDebug = false,
                        sideMargin = 0.dp,
                        modifier = Modifier.testTag("list"),
                        scrollPosition = position,
                    ) { model, _, _, modifier, _ -> Cell(model, modifier, clickable = false) }
                }
            }
        }
        val restingTop = top(0)
        onNodeWithTag("list").performScrollToIndex(10)
        waitForIdle()
        assertTrue(!exists(0))

        runOnIdle {
            host.saved = checkNotNull(host.registry).performSave()
            position = ListScrollPosition(initialFirstVisibleItemIndex = 2)
        }
        host.shown = false
        waitForIdle()
        host.shown = true
        waitForIdle()

        assertEquals(restingTop, top(2), "the holder's row is at the top")
        assertTrue(!exists(0), "the saved row above it is not shown")
        assertEquals(2, checkNotNull(position).firstVisibleItemIndex)
    }

    @Test
    fun `the arriving list owns the holder and the leaving list stops writing`() = runComposeUiTest {
        val position = ListScrollPosition()
        var secondShown by mutableStateOf(false)
        setContent {
            Box(Modifier.width(400.dp).height(768.dp)) {
                Box(Modifier.width(200.dp).height(768.dp)) {
                    ListScreen(
                        state = state,
                        actionSink = NoSink,
                        showDebug = false,
                        sideMargin = 0.dp,
                        modifier = Modifier.testTag("list-a"),
                        scrollPosition = position,
                    ) { model, _, _, modifier, _ -> Cell(model, modifier, false, "a") }
                }
                if (secondShown) {
                    Box(Modifier.width(200.dp).height(768.dp)) {
                        ListScreen(
                            state = state,
                            actionSink = NoSink,
                            showDebug = false,
                            sideMargin = 0.dp,
                            modifier = Modifier.testTag("list-b"),
                            scrollPosition = position,
                        ) { model, _, _, modifier, _ -> Cell(model, modifier, false, "b") }
                    }
                }
            }
        }
        onNodeWithTag("list-a").performScrollToIndex(8)
        waitForIdle()
        assertEquals(8, position.firstVisibleItemIndex)

        secondShown = true
        waitForIdle()
        assertTrue(existsTag("b-row-8"), "the arriving list starts at the holder's position")

        onNodeWithTag("list-b").performScrollToIndex(3)
        waitForIdle()
        assertEquals(3, position.firstVisibleItemIndex)

        onNodeWithTag("list-a").performScrollToIndex(15)
        waitForIdle()
        assertEquals(3, position.firstVisibleItemIndex, "the leaving list no longer writes")
    }

    @Test
    fun `an onlyIfHidden focus request for a visible row does not move a held list`() = runComposeUiTest {
        val position = ListScrollPosition(initialFirstVisibleItemIndex = 10)
        val request = ListScrollRequest(dataId = 12, onlyIfHidden = true, focus = true)
        val handled = mutableListOf<ListScrollRequest>()
        renderList(position, request, handled::add)
        waitForIdle()

        onNodeWithTag("row-12").assertIsFocused()
        assertEquals(10, position.firstVisibleItemIndex)
        assertTrue(exists(10))
        assertTrue(!exists(0))
        assertEquals(listOf(request), handled)
    }

    @Test
    fun `GridScreen starts at the holder's position and writes to it`() = runComposeUiTest {
        val position = ListScrollPosition(initialFirstVisibleItemIndex = 20)
        setContent {
            Box(Modifier.width(400.dp).height(768.dp)) {
                GridScreen(
                    state = ListStateActual(columnType = ColumnType.Regular(200), listItems = gridItems),
                    actionSink = NoSink,
                    showDebug = false,
                    numberOfColumns = 2,
                    staggered = false,
                    allowHorizScroller = false,
                    sideMargin = 0.dp,
                    modifier = Modifier.testTag("grid"),
                    scrollPosition = position,
                ) { model, _, _, modifier, _ -> Cell(model, modifier, false, "g") }
            }
        }
        waitForIdle()

        assertTrue(existsTag("g-row-20"))
        assertTrue(!existsTag("g-row-0"))

        onNodeWithTag("grid").performScrollToIndex(30)
        waitForIdle()
        assertEquals(30, position.firstVisibleItemIndex)
    }

    @Test
    fun `a staggered GridScreen ignores the holder`() = runComposeUiTest {
        val position = ListScrollPosition(initialFirstVisibleItemIndex = 20)
        setContent {
            Box(Modifier.width(400.dp).height(768.dp)) {
                GridScreen(
                    state = ListStateActual(
                        columnType = ColumnType.Staggered(200, allowHorizScroller = false),
                        listItems = items,
                    ),
                    actionSink = NoSink,
                    showDebug = false,
                    numberOfColumns = 2,
                    staggered = true,
                    allowHorizScroller = false,
                    sideMargin = 0.dp,
                    modifier = Modifier.testTag("grid"),
                    scrollPosition = position,
                ) { model, _, _, modifier, _ -> Cell(model, modifier, false, "s") }
            }
        }
        waitForIdle()

        assertTrue(existsTag("s-row-0"))
        assertEquals(20, position.firstVisibleItemIndex)
    }

    @Test
    fun `AdaptiveListScreen passes the holder to the list it picks`() = runComposeUiTest {
        val position = ListScrollPosition(initialFirstVisibleItemIndex = 10)
        setContent {
            Box(Modifier.width(400.dp).height(768.dp)) {
                AdaptiveListScreen(
                    state = state,
                    actionSink = NoSink,
                    showDebug = false,
                    widthClass = WidthClass.COMPACT,
                    sideMargin = 0.dp,
                    modifier = Modifier.testTag("adaptive"),
                    scrollPosition = position,
                ) { model, _, _, modifier, _ -> Cell(model, modifier, false, "a") }
            }
        }
        waitForIdle()

        assertTrue(existsTag("a-row-10"))
        assertTrue(!existsTag("a-row-0"))

        onNodeWithTag("adaptive").performScrollToIndex(15)
        waitForIdle()
        assertEquals(15, position.firstVisibleItemIndex)
    }

    private companion object {
        /** The list screens' own padding above the first row, at the tests' density of one. */
        const val TOP_PADDING = 16f

        @Composable
        fun Cell(
            model: ListModel,
            modifier: Modifier,
            clickable: Boolean,
            prefix: String = "row",
        ) {
            val tag = if (prefix == "row") "row-${model.dataId}" else "$prefix-row-${model.dataId}"
            Box(
                modifier
                    .fillMaxWidth()
                    .height(40.dp)
                    .testTag(tag)
                    .then(if (clickable) Modifier.clickable {} else Modifier),
            )
        }
    }
}
