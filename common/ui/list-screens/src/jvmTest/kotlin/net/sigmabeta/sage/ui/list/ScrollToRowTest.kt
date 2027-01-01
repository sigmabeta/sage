package net.sigmabeta.sage.ui.list

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.LocalSaveableStateRegistry
import androidx.compose.runtime.saveable.SaveableStateRegistry
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotFocused
import androidx.compose.ui.test.getBoundsInRoot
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
import net.sigmabeta.sage.list.ListScrollRequest
import net.sigmabeta.sage.list.ListStateActual
import net.sigmabeta.sage.list.PaginationType
import net.sigmabeta.sage.list.WidthClass
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * A list or grid screen carrying a [ListScrollRequest] scrolls to the row with the requested
 * `dataId`, optionally only when it is hidden, and reports the request handled once. Rows are 40dp
 * in a 400x768dp window with 16dp of padding above the first and below the last; grid rows add 8dp
 * of spacing.
 */
@OptIn(ExperimentalTestApi::class)
@Suppress("LargeClass") // One shared screen harness and state cover every scroll request case.
class ScrollToRowTest {
    private class Row(override val dataId: Long) : ListModel() {
        override val columns = 1
    }

    private object NoSink : ActionSink {
        override fun sendAction(action: SageAction) = Unit
    }

    private var items by mutableStateOf<List<ListModel>>(rows(0, 50))
    private var request by mutableStateOf<ListScrollRequest?>(null)
    private var rowFocusable by mutableStateOf(false)
    private var sideMargin by mutableStateOf(0.dp)
    private var bottomInset by mutableStateOf(0.dp)
    private var adaptiveWidthClass by mutableStateOf(WidthClass.COMPACT)
    private var shown by mutableStateOf(true)
    private var dropOnHandle = true
    private var onHandledHook: ((ListScrollRequest) -> Unit)? = null
    private val handled = mutableListOf<ListScrollRequest>()

    private fun handle(request: ListScrollRequest) {
        handled += request
        if (dropOnHandle && this.request === request) this.request = null
        onHandledHook?.invoke(request)
    }

    private fun rows(from: Long, count: Int): List<ListModel> =
        (from until from + count).map { Row(it) }

    private fun state(
        columnType: ColumnType = ColumnType.One,
        paginationType: PaginationType = PaginationType.None,
    ) = ListStateActual(
        columnType = columnType,
        listItems = items.toImmutableList(),
        paginationType = paginationType,
    )

    private fun ComposeUiTest.renderList() = setContent {
        CompositionLocalProvider(LocalListBottomInset provides bottomInset) {
            Box(Modifier.width(400.dp).height(768.dp)) {
                if (shown) {
                    ListScreen(
                        state = state(),
                        actionSink = NoSink,
                        showDebug = false,
                        sideMargin = sideMargin,
                        modifier = Modifier.testTag(SCREEN),
                        scrollRequest = request,
                        onScrollRequestHandled = ::handle,
                    ) { model, _, _, modifier, _ -> Cell(model, modifier) }
                }
            }
        }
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

        fun saveAndRestore(test: ComposeUiTest, beforeRestore: () -> Unit = {}) {
            test.runOnIdle {
                saved = checkNotNull(registry).performSave()
                beforeRestore()
            }
            shown = false
            test.waitForIdle()
            shown = true
            test.waitForIdle()
        }
    }

    private fun ComposeUiTest.renderRestorable(host: SaveRestoreHost) = setContent {
        host.Host {
            Box(Modifier.width(400.dp).height(768.dp)) {
                ListScreen(
                    state = state(),
                    actionSink = NoSink,
                    showDebug = false,
                    sideMargin = 0.dp,
                    modifier = Modifier.testTag(SCREEN),
                    scrollRequest = request,
                    onScrollRequestHandled = ::handle,
                ) { model, _, _, modifier, _ -> Cell(model, modifier) }
            }
        }
    }

    private fun ComposeUiTest.renderRestorableGrid(host: SaveRestoreHost) = setContent {
        host.Host {
            Box(Modifier.width(400.dp).height(768.dp)) {
                GridScreen(
                    state = state(ColumnType.Regular(200)),
                    actionSink = NoSink,
                    showDebug = false,
                    numberOfColumns = 2,
                    staggered = false,
                    allowHorizScroller = false,
                    sideMargin = 0.dp,
                    modifier = Modifier.testTag(SCREEN),
                    scrollRequest = request,
                    onScrollRequestHandled = ::handle,
                ) { model, _, _, modifier, _ -> Cell(model, modifier) }
            }
        }
    }

    private fun ComposeUiTest.renderListInSaveableStateHolder() = setContent {
        CompositionLocalProvider(LocalListBottomInset provides bottomInset) {
            val holder = rememberSaveableStateHolder()
            Box(Modifier.width(400.dp).height(768.dp)) {
                if (shown) {
                    key("list-screen") {
                        holder.SaveableStateProvider("list-screen") {
                            ListScreen(
                                state = state(),
                                actionSink = NoSink,
                                showDebug = false,
                                sideMargin = sideMargin,
                                modifier = Modifier.testTag(SCREEN),
                                scrollRequest = request,
                                onScrollRequestHandled = ::handle,
                            ) { model, _, _, modifier, _ -> Cell(model, modifier) }
                        }
                    }
                }
            }
        }
    }

    private fun ComposeUiTest.renderPagedList() = setContent {
        Box(Modifier.width(400.dp).height(768.dp)) {
            ListScreen(
                state = state(paginationType = PaginationType.Standard(pageSize = 20)),
                actionSink = NoSink,
                showDebug = false,
                sideMargin = 0.dp,
                modifier = Modifier.testTag(SCREEN),
                scrollRequest = request,
                onScrollRequestHandled = ::handle,
            ) { model, _, _, modifier, _ -> Cell(model, modifier) }
        }
    }

    private fun ComposeUiTest.renderAdaptiveSwitch() = setContent {
        Box(Modifier.width(900.dp).height(768.dp)) {
            AdaptiveListScreen(
                state = state(ColumnType.Regular(300)),
                actionSink = NoSink,
                showDebug = false,
                widthClass = adaptiveWidthClass,
                sideMargin = 0.dp,
                modifier = Modifier.testTag(SCREEN),
                scrollRequest = request,
                onScrollRequestHandled = ::handle,
            ) { model, _, _, modifier, _ -> Cell(model, modifier) }
        }
    }

    private fun ComposeUiTest.addRowAt(index: Int, id: Long) {
        items = items.toMutableList().apply { add(index, Row(id)) }
        waitForIdle()
    }

    private fun ComposeUiTest.renderGrid(staggered: Boolean) = setContent {
        CompositionLocalProvider(LocalListBottomInset provides bottomInset) {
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
                    onScrollRequestHandled = ::handle,
                ) { model, _, _, modifier, _ -> Cell(model, modifier) }
            }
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
                onScrollRequestHandled = ::handle,
            ) { model, _, _, modifier, _ -> Cell(model, modifier) }
        }
    }

    private fun ComposeUiTest.renderListWithClickableRows(focusable: Boolean) {
        rowFocusable = focusable
        setContent {
            Box(Modifier.width(400.dp).height(768.dp)) {
                ListScreen(
                    state = state(),
                    actionSink = NoSink,
                    showDebug = false,
                    sideMargin = 0.dp,
                    modifier = Modifier.testTag(SCREEN),
                    scrollRequest = request,
                    onScrollRequestHandled = ::handle,
                ) { model, _, _, modifier, _ ->
                    Box(
                        modifier
                            .fillMaxWidth()
                            .height(40.dp)
                            .testTag("row-${model.dataId}")
                            .then(if (rowFocusable) Modifier.clickable {} else Modifier),
                    )
                }
            }
        }
    }

    private fun ComposeUiTest.renderFocusGrid() = setContent {
        Box(Modifier.width(400.dp).height(768.dp)) {
            GridScreen(
                state = state(ColumnType.Regular(200)),
                actionSink = NoSink,
                showDebug = false,
                numberOfColumns = 2,
                staggered = false,
                allowHorizScroller = false,
                sideMargin = 0.dp,
                modifier = Modifier.testTag(SCREEN),
                scrollRequest = request,
                onScrollRequestHandled = ::handle,
            ) { model, _, _, modifier, _ ->
                Box(
                    modifier
                        .fillMaxWidth()
                        .height(40.dp)
                        .testTag("row-${model.dataId}")
                        .clickable {},
                )
            }
        }
    }

    private fun ComposeUiTest.top(id: Long): Dp = onNodeWithTag("row-$id").getBoundsInRoot().top

    private fun ComposeUiTest.bottom(id: Long): Dp = onNodeWithTag("row-$id").getBoundsInRoot().bottom

    private fun ComposeUiTest.send(target: Long, onlyIfHidden: Boolean = false): ListScrollRequest {
        val newRequest = ListScrollRequest(dataId = target, onlyIfHidden = onlyIfHidden)
        request = newRequest
        waitForIdle()
        return newRequest
    }

    @Test
    fun `a list scrolls a row to the top`() = runComposeUiTest {
        renderList()
        waitForIdle()
        val restingTop = top(0)

        val sent = send(20)

        onNodeWithTag("row-20").assertIsDisplayed()
        assertEquals(restingTop, top(20), "the requested row sits where the first row rests")
        assertEquals(listOf(sent), handled, "the caller is told the request was handled")
    }

    @Test
    fun `onlyIfHidden leaves an already visible row where it is`() = runComposeUiTest {
        renderList()
        waitForIdle()
        val restingTop = top(0)
        val rowTop = top(3)

        val sent = send(3, onlyIfHidden = true)

        assertEquals(restingTop, top(0), "the list did not move")
        assertEquals(rowTop, top(3), "the visible row stayed put")
        assertEquals(listOf(sent), handled)
    }

    @Test
    fun `a partly hidden row moves up until it is whole when onlyIfHidden is set`() = runComposeUiTest {
        renderList()
        waitForIdle()
        onNodeWithTag(SCREEN).performTouchInput {
            swipeUp(startY = centerY, endY = centerY - 20f, durationMillis = 1_000)
        }
        waitForIdle()
        val restingTop = top(0)
        assertTrue(restingTop < 16.dp, "the list moved slightly off its top")

        assertTrue(top(18) < 752.dp, "the row is partly in view")
        send(18, onlyIfHidden = true)

        assertEquals(752.dp, bottom(18), "the partly hidden row rests above the bottom padding")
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

        val sent = send(999)

        assertEquals(restingTop, top(0), "the list did not move")
        assertTrue(handled.isEmpty(), "the request was not carried out")
        assertEquals(sent, request, "the request waits for its row")
    }

    @Test
    fun `a grid scrolls a cell to the top`() = runComposeUiTest {
        renderGrid(staggered = false)
        waitForIdle()
        val restingTop = top(0)

        val sent = send(6)

        assertEquals(restingTop, top(6), "the requested cell sits where the first cell rests")
        assertEquals(restingTop, top(7), "its row shares the top edge")
        assertEquals(listOf(sent), handled)
    }

    @Test
    fun `a staggered grid scrolls a cell to the top`() = runComposeUiTest {
        renderGrid(staggered = true)
        waitForIdle()
        val restingTop = top(0)

        val sent = send(6)

        assertEquals(restingTop, top(6), "the requested cell sits where the first cell rests")
        assertEquals(listOf(sent), handled)
    }

    @Test
    fun `onlyIfHidden leaves a visible grid cell where it is`() = runComposeUiTest {
        renderGrid(staggered = false)
        waitForIdle()
        val restingTop = top(0)
        val cellTop = top(3)

        val sent = send(3, onlyIfHidden = true)

        assertEquals(restingTop, top(0), "the grid did not move")
        assertEquals(cellTop, top(3), "the visible cell stayed put")
        assertEquals(listOf(sent), handled)
    }

    @Test
    fun `AdaptiveListScreen forwards the request to the grid it picks`() = runComposeUiTest {
        renderAdaptiveGrid()
        waitForIdle()
        val restingTop = top(0)

        val sent = send(3)

        assertEquals(restingTop, top(3), "the adaptive grid scrolled to the cell")
        assertEquals(listOf(sent), handled)
    }

    @Test
    fun `a request waits for its row to arrive and then scrolls to it`() = runComposeUiTest {
        renderList()
        waitForIdle()
        val sent = send(100)
        assertTrue(handled.isEmpty(), "the row is not in the list yet")

        items = items.toMutableList().apply {
            removeAt(20)
            add(20, Row(100))
        }
        waitForIdle()

        assertEquals(16.dp, top(100), "the row arrived and was scrolled to the top")
        assertEquals(listOf(sent), handled, "the request was carried out once")
    }

    @Test
    fun `a handled request does not run again on recomposition or changed rows`() = runComposeUiTest {
        dropOnHandle = false
        renderList()
        waitForIdle()
        val sent = send(20)
        assertEquals(16.dp, top(20))

        onNodeWithTag(SCREEN).performScrollToIndex(45)
        waitForIdle()
        val row45Top = top(45)

        sideMargin = 8.dp
        waitForIdle()
        assertEquals(row45Top, top(45), "recomposition did not scroll back to row 20")

        items = items + Row(50)
        waitForIdle()
        assertEquals(row45Top, top(45), "changing rows did not scroll back to row 20")
        assertEquals(listOf(sent), handled, "the request was reported once")
    }

    @Test
    fun `a handled request does not run again when the screen is shown again`() = runComposeUiTest {
        dropOnHandle = false
        renderListInSaveableStateHolder()
        waitForIdle()
        val sent = send(20)
        assertEquals(16.dp, top(20))

        shown = false
        waitForIdle()
        shown = true
        waitForIdle()

        assertEquals(16.dp, top(20), "the restored position and request both stay at row 20")
        assertEquals(listOf(sent), handled, "the request was reported once")
    }

    @Test
    fun `a request wins over a restored scroll position`() = runComposeUiTest {
        val host = SaveRestoreHost()
        renderRestorable(host)
        waitForIdle()
        onNodeWithTag(SCREEN).performScrollToIndex(30)
        waitForIdle()
        assertEquals(16.dp, top(30), "the list rests at row 30 before saving")

        val restoredRequest = ListScrollRequest(dataId = 5)
        host.saveAndRestore(this) { request = restoredRequest }

        assertEquals(16.dp, top(5), "the request put row 5 at the top instead of restored row 30")
        assertEquals(listOf(restoredRequest), handled)
    }

    @Test
    fun `a handled request is not carried out again after restoring`() = runComposeUiTest {
        val host = SaveRestoreHost()
        renderRestorable(host)
        waitForIdle()
        val sent = send(5)
        assertEquals(16.dp, top(5))
        onNodeWithTag(SCREEN).performScrollToIndex(30)
        waitForIdle()
        assertEquals(16.dp, top(30))

        host.saveAndRestore(this)

        assertEquals(16.dp, top(30), "the restored position stayed where it was saved")
        assertEquals(listOf(sent), handled, "the request was reported once")
    }

    @Test
    fun `a saved handled id stops a restore from running a retained request again`() = runComposeUiTest {
        dropOnHandle = false
        val host = SaveRestoreHost()
        renderRestorable(host)
        waitForIdle()
        val sent = send(5)
        assertEquals(16.dp, top(5))
        onNodeWithTag(SCREEN).performScrollToIndex(30)
        waitForIdle()
        assertEquals(16.dp, top(30))

        host.saveAndRestore(this)

        assertEquals(16.dp, top(30), "the restored position stayed where it was saved")
        assertEquals(listOf(sent), handled, "the request was reported once")
    }

    @Test
    fun `a user drag while a request waits is not fought`() = runComposeUiTest {
        renderList()
        waitForIdle()
        val sent = send(100)
        assertTrue(handled.isEmpty())

        onNodeWithTag(SCREEN).performTouchInput {
            swipeUp(startY = centerY, endY = centerY - 120f, durationMillis = 1_000)
        }
        waitForIdle()

        assertEquals(listOf(sent), handled, "the pending request was dropped for the user's drag")
        val draggedTop = top(2)

        items = items.toMutableList().apply {
            removeAt(20)
            add(20, Row(100))
        }
        waitForIdle()

        assertEquals(draggedTop, top(2), "the row arriving later did not move the user's view")
        assertEquals(listOf(sent), handled)
    }

    @Test
    fun `a waiting request on a grid scrolls when the cell arrives`() = runComposeUiTest {
        renderGrid(staggered = false)
        waitForIdle()
        val sent = send(100)
        assertTrue(handled.isEmpty())

        items = items.toMutableList().apply {
            removeAt(6)
            add(6, Row(100))
        }
        waitForIdle()

        assertEquals(16.dp, top(100), "the grid scrolled to the newly arrived cell")
        assertEquals(listOf(sent), handled)
    }

    @Test
    fun `a waiting request on a staggered grid scrolls when the cell arrives`() = runComposeUiTest {
        renderGrid(staggered = true)
        waitForIdle()
        val sent = send(100)
        assertTrue(handled.isEmpty())

        items = items.toMutableList().apply {
            removeAt(6)
            add(6, Row(100))
        }
        waitForIdle()

        assertEquals(16.dp, top(100), "the staggered grid scrolled to the newly arrived cell")
        assertEquals(listOf(sent), handled)
    }

    @Test
    fun `onlyIfHidden on a restored list leaves a visible row alone`() = runComposeUiTest {
        val host = SaveRestoreHost()
        renderRestorable(host)
        waitForIdle()
        onNodeWithTag(SCREEN).performScrollToIndex(30)
        waitForIdle()
        assertEquals(16.dp, top(30), "the list rests at row 30 before saving")

        val restoredRequest = ListScrollRequest(dataId = 32, onlyIfHidden = true)
        host.saveAndRestore(this) { request = restoredRequest }

        assertEquals(16.dp, top(30), "the restored position stayed where the row is already whole")
        assertEquals(listOf(restoredRequest), handled)
    }

    @Test
    fun `onlyIfHidden on a restored list scrolls when the row is not visible`() = runComposeUiTest {
        val host = SaveRestoreHost()
        renderRestorable(host)
        waitForIdle()
        onNodeWithTag(SCREEN).performScrollToIndex(30)
        waitForIdle()
        assertEquals(16.dp, top(30), "the list rests at row 30 before saving")

        val restoredRequest = ListScrollRequest(dataId = 5, onlyIfHidden = true)
        host.saveAndRestore(this) { request = restoredRequest }

        assertEquals(16.dp, top(5), "the hidden row went to the top over the restored position")
        assertEquals(listOf(restoredRequest), handled)
    }

    @Test
    fun `onlyIfHidden on a restored grid leaves a visible cell alone`() = runComposeUiTest {
        val host = SaveRestoreHost()
        renderRestorableGrid(host)
        waitForIdle()
        onNodeWithTag(SCREEN).performScrollToIndex(10)
        waitForIdle()
        assertEquals(16.dp, top(10), "the grid rests at row 5 before saving")

        val restoredRequest = ListScrollRequest(dataId = 12, onlyIfHidden = true)
        host.saveAndRestore(this) { request = restoredRequest }

        assertEquals(16.dp, top(10), "the restored position stayed where the cell is already whole")
        assertEquals(listOf(restoredRequest), handled)
    }

    @Test
    fun `onlyIfHidden on a restored grid scrolls when the cell is not visible`() = runComposeUiTest {
        val host = SaveRestoreHost()
        renderRestorableGrid(host)
        waitForIdle()
        onNodeWithTag(SCREEN).performScrollToIndex(10)
        waitForIdle()
        assertEquals(16.dp, top(10), "the grid rests at row 5 before saving")

        val restoredRequest = ListScrollRequest(dataId = 2, onlyIfHidden = true)
        host.saveAndRestore(this) { request = restoredRequest }

        assertEquals(16.dp, top(2), "the hidden cell went to the top over the restored position")
        assertEquals(listOf(restoredRequest), handled)
    }

    @Test
    fun `a row under the bottom content padding is not wholly visible in a list`() = runComposeUiTest {
        bottomInset = 120.dp
        renderList()
        waitForIdle()
        val restingTop = top(0)

        send(14, onlyIfHidden = true)
        assertEquals(restingTop, top(0), "a row above the bottom padding is wholly visible")

        send(15, onlyIfHidden = true)
        assertEquals(632.dp, bottom(15), "a row partly under the bottom padding moved above it")
    }

    @Test
    fun `a row under the bottom content padding is not wholly visible in a grid`() = runComposeUiTest {
        bottomInset = 300.dp
        renderGrid(staggered = false)
        waitForIdle()
        val restingTop = top(0)

        send(16, onlyIfHidden = true)
        assertEquals(restingTop, top(0), "a cell above the bottom padding is wholly visible")

        send(18, onlyIfHidden = true)
        assertEquals(452.dp, bottom(18), "a cell partly under the bottom padding moved above it")
    }

    @Test
    fun `focus focuses a visible row when onlyIfHidden is set`() = runComposeUiTest {
        renderListWithClickableRows(focusable = true)
        waitForIdle()
        val restingTop = top(0)
        val focusRequest = ListScrollRequest(dataId = 3, onlyIfHidden = true, focus = true)

        request = focusRequest
        waitForIdle()

        assertEquals(restingTop, top(0), "the list did not move")
        onNodeWithTag("row-3").assertIsFocused()
        assertEquals(listOf(focusRequest), handled)
    }

    @Test
    fun `focus is dropped when its row leaves the list before it is focused`() = runComposeUiTest {
        renderListWithClickableRows(focusable = true)
        waitForIdle()
        val focusRequest = ListScrollRequest(dataId = 20, focus = true)
        onHandledHook = { handledRequest ->
            if (handledRequest === focusRequest) {
                items = items.filterNot { it.dataId == 20L }
            }
        }

        request = focusRequest
        waitForIdle()

        assertEquals(listOf(focusRequest), handled)
        onAllNodes(SemanticsMatcher.expectValue(SemanticsProperties.Focused, true))
            .assertCountEquals(0)
        onHandledHook = null

        items = items.toMutableList().apply { add(20, Row(20)) }
        waitForIdle()
        onNodeWithTag(SCREEN).performScrollToIndex(20)
        waitForIdle()
        onNodeWithTag("row-20").assertIsDisplayed().assertIsNotFocused()
    }

    @Test
    fun `focus moves to the requested row's click target after scrolling`() = runComposeUiTest {
        renderListWithClickableRows(focusable = true)
        waitForIdle()
        val focusRequest = ListScrollRequest(dataId = 20, focus = true)

        request = focusRequest
        waitForIdle()

        onNodeWithTag("row-20").assertIsDisplayed().assertIsFocused()
        assertEquals(listOf(focusRequest), handled)
    }

    @Test
    fun `a request without focus leaves focus alone`() = runComposeUiTest {
        renderListWithClickableRows(focusable = true)
        waitForIdle()

        send(20)

        onNodeWithTag("row-20").assertIsDisplayed().assertIsNotFocused()
    }

    @Test
    fun `focus does nothing when the row has no focusable`() = runComposeUiTest {
        renderListWithClickableRows(focusable = false)
        waitForIdle()
        val focusRequest = ListScrollRequest(dataId = 20, focus = true)

        request = focusRequest
        waitForIdle()

        assertEquals(16.dp, top(20), "the row still scrolled to the top")
        onAllNodes(SemanticsMatcher.expectValue(SemanticsProperties.Focused, true))
            .assertCountEquals(0)
        assertEquals(listOf(focusRequest), handled)

        rowFocusable = true
        waitForIdle()
        onNodeWithTag("row-20").assertIsDisplayed().assertIsNotFocused()
    }

    @Test
    fun `focus waits for a row that arrives later`() = runComposeUiTest {
        renderListWithClickableRows(focusable = true)
        waitForIdle()
        val focusRequest = ListScrollRequest(dataId = 100, focus = true)
        request = focusRequest
        waitForIdle()
        assertTrue(handled.isEmpty())

        items = items.toMutableList().apply {
            removeAt(20)
            add(20, Row(100))
        }
        waitForIdle()

        onNodeWithTag("row-100").assertIsDisplayed().assertIsFocused()
        assertEquals(listOf(focusRequest), handled)
    }

    @Test
    fun `focus moves to a grid cell's click target`() = runComposeUiTest {
        renderFocusGrid()
        waitForIdle()
        val focusRequest = ListScrollRequest(dataId = 6, focus = true)

        request = focusRequest
        waitForIdle()

        onNodeWithTag("row-6").assertIsDisplayed().assertIsFocused()
        assertEquals(listOf(focusRequest), handled)
    }

    @Test
    fun `onlyIfHidden waits for loading rows to be measured before deciding on a list`() = runComposeUiTest {
        items = rows(100, 5)
        renderList()
        waitForIdle()
        val pendingRequest = ListScrollRequest(dataId = 3, onlyIfHidden = true)
        request = pendingRequest
        waitForIdle()
        assertTrue(handled.isEmpty(), "row 3 is not loaded yet")

        items = rows(0, 50)
        waitForIdle()

        assertEquals(16.dp, top(0), "the list stayed at the top")
        assertEquals(136.dp, top(3), "row 3 was already visible and stayed put")
        assertEquals(listOf(pendingRequest), handled)
    }

    @Test
    fun `onlyIfHidden waits for loading rows to be measured before deciding on a grid`() = runComposeUiTest {
        items = rows(100, 5)
        renderGrid(staggered = false)
        waitForIdle()
        val pendingRequest = ListScrollRequest(dataId = 3, onlyIfHidden = true)
        request = pendingRequest
        waitForIdle()
        assertTrue(handled.isEmpty(), "the cell is not loaded yet")

        items = rows(0, 50)
        waitForIdle()

        assertEquals(16.dp, top(0), "the grid stayed at the top")
        assertEquals(64.dp, top(3), "the cell was already visible and stayed put")
        assertEquals(listOf(pendingRequest), handled)
    }

    @Test
    fun `onlyIfHidden waits for loading rows to be measured before deciding on a staggered grid`() = runComposeUiTest {
        items = rows(100, 5)
        renderGrid(staggered = true)
        waitForIdle()
        val pendingRequest = ListScrollRequest(dataId = 3, onlyIfHidden = true)
        request = pendingRequest
        waitForIdle()
        assertTrue(handled.isEmpty(), "the cell is not loaded yet")

        items = rows(0, 50)
        waitForIdle()

        assertEquals(16.dp, top(0), "the staggered grid stayed at the top")
        assertEquals(56.dp, top(3), "the cell was already visible and stayed put")
        assertEquals(listOf(pendingRequest), handled)
    }

    @Test
    fun `onlyIfHidden scrolls to a list row that moved after the old layout`() = runComposeUiTest {
        items = rows(0, 80)
        renderListWithClickableRows(focusable = true)
        waitForIdle()
        val focusRequest = ListScrollRequest(dataId = 3, onlyIfHidden = true, focus = true)
        items = items.toMutableList().apply {
            removeAt(3)
            add(40, Row(3))
        }
        request = focusRequest
        waitForIdle()

        assertEquals(16.dp, top(3), "the moved row was hidden and moved to the top")
        onNodeWithTag("row-3").assertIsFocused()
        assertEquals(listOf(focusRequest), handled)
    }

    @Test
    fun `onlyIfHidden scrolls to a grid cell that moved after the old layout`() = runComposeUiTest {
        items = rows(0, 80)
        renderGrid(staggered = false)
        waitForIdle()
        val pendingRequest = ListScrollRequest(dataId = 3, onlyIfHidden = true)
        items = items.toMutableList().apply {
            removeAt(3)
            add(40, Row(3))
        }
        request = pendingRequest
        waitForIdle()

        assertEquals(16.dp, top(3), "the moved cell was hidden and moved to the top")
        assertEquals(listOf(pendingRequest), handled)
    }

    @Test
    fun `onlyIfHidden scrolls to a staggered cell that moved after the old layout`() = runComposeUiTest {
        items = rows(0, 80)
        renderGrid(staggered = true)
        waitForIdle()
        val pendingRequest = ListScrollRequest(dataId = 3, onlyIfHidden = true)
        items = items.toMutableList().apply {
            removeAt(3)
            add(40, Row(3))
        }
        request = pendingRequest
        waitForIdle()

        assertEquals(16.dp, top(3), "the moved cell was hidden and moved to the top")
        assertEquals(listOf(pendingRequest), handled)
    }

    @Test
    fun `a scroll request into the previous page wins over pagination`() = runComposeUiTest {
        items = rows(20, 20)
        renderPagedList()
        waitForIdle()
        assertEquals(16.dp, top(20), "the first page rests at row 20")
        val pendingRequest = ListScrollRequest(dataId = 5)
        request = pendingRequest
        waitForIdle()
        assertTrue(handled.isEmpty(), "row 5 is not loaded yet")

        items = rows(0, 40)
        waitForIdle()

        assertEquals(16.dp, top(5), "the requested row is at the top, not the pagination anchor")
        assertEquals(listOf(pendingRequest), handled)
    }

    @Test
    fun `a scroll request carried out while a page loads keeps the list there`() = runComposeUiTest {
        items = rows(20, 20)
        renderPagedList()
        waitForIdle()
        val sent = send(21)
        assertEquals(16.dp, top(21))
        assertEquals(listOf(sent), handled)

        items = rows(0, 40)
        waitForIdle()

        assertEquals(16.dp, top(21), "the prepended page did not take the list back to the old anchor")
        assertEquals(listOf(sent), handled)
    }

    @Test
    fun `a handled request is not carried out again when AdaptiveListScreen switches layout`() = runComposeUiTest {
        dropOnHandle = false
        renderAdaptiveSwitch()
        waitForIdle()
        val sent = send(20)
        assertEquals(16.dp, top(20), "the list scrolled to the row")

        adaptiveWidthClass = WidthClass.MEDIUM
        waitForIdle()

        assertEquals(listOf(sent), handled, "the grid did not carry out the handled request again")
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
