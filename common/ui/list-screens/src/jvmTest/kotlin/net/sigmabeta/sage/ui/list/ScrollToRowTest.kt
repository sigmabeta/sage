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
    private var sideMargin by mutableStateOf(0.dp)
    private var shown by mutableStateOf(true)
    private val handled = mutableListOf<ListScrollRequest>()

    private fun rows(from: Long, count: Int): List<ListModel> =
        (from until from + count).map { Row(it) }

    private fun state(columnType: ColumnType = ColumnType.One) = ListStateActual(
        columnType = columnType,
        listItems = items.toImmutableList(),
    )

    private fun ComposeUiTest.renderList() = setContent {
        Box(Modifier.width(400.dp).height(768.dp)) {
            if (shown) {
                ListScreen(
                    state = state(),
                    actionSink = NoSink,
                    showDebug = false,
                    sideMargin = sideMargin,
                    modifier = Modifier.testTag(SCREEN),
                    scrollRequest = request,
                    onScrollRequestHandled = { handled += it },
                ) { model, _, _, modifier, _ -> Cell(model, modifier) }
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
                    onScrollRequestHandled = { handled += it },
                ) { model, _, _, modifier, _ -> Cell(model, modifier) }
            }
        }
    }

    private fun ComposeUiTest.addRowAt(index: Int, id: Long) {
        items = items.toMutableList().apply { add(index, Row(id)) }
        waitForIdle()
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

    private fun ComposeUiTest.renderListWithClickableRows(focusable: Boolean) = setContent {
        Box(Modifier.width(400.dp).height(768.dp)) {
            ListScreen(
                state = state(),
                actionSink = NoSink,
                showDebug = false,
                sideMargin = 0.dp,
                modifier = Modifier.testTag(SCREEN),
                scrollRequest = request,
                onScrollRequestHandled = { handled += it },
            ) { model, _, _, modifier, _ ->
                Box(
                    modifier
                        .fillMaxWidth()
                        .height(40.dp)
                        .testTag("row-${model.dataId}")
                        .then(if (focusable) Modifier.clickable {} else Modifier),
                )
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
                onScrollRequestHandled = { handled += it },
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

    @Test
    fun `a request waits for its row to arrive and then scrolls to it`() = runComposeUiTest {
        renderList()
        waitForIdle()
        send(100)
        assertTrue(handled.isEmpty(), "the row is not in the list yet")

        items = items.toMutableList().apply {
            removeAt(20)
            add(20, Row(100))
        }
        waitForIdle()

        assertEquals(16.dp, top(100), "the row arrived and was scrolled to the top")
        assertEquals(listOf(request), handled, "the request was carried out once")
    }

    @Test
    fun `a handled request does not run again on recomposition or changed rows`() = runComposeUiTest {
        renderList()
        waitForIdle()
        send(20)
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
        assertEquals(1, handled.size, "the request was reported once")
    }

    @Test
    fun `a handled request does not run again when the screen is shown again`() = runComposeUiTest {
        renderList()
        waitForIdle()
        send(20)
        assertEquals(16.dp, top(20))

        shown = false
        waitForIdle()
        shown = true
        waitForIdle()

        onNodeWithTag("row-0").assertIsDisplayed()
        assertTrue(top(0) == 16.dp, "the new screen starts at the top, not row 20")
        assertEquals(1, handled.size, "the request was reported once")
    }

    @Test
    fun `a request wins over a restored scroll position`() = runComposeUiTest {
        val host = SaveRestoreHost()
        renderRestorable(host)
        waitForIdle()
        onNodeWithTag(SCREEN).performScrollToIndex(30)
        waitForIdle()
        assertEquals(16.dp, top(30), "the list rests at row 30 before saving")

        host.saveAndRestore(this) { request = ListScrollRequest(dataId = 5) }

        assertEquals(16.dp, top(5), "the request put row 5 at the top instead of restored row 30")
        assertEquals(listOf(request), handled)
    }

    @Test
    fun `a handled request is not carried out again after restoring`() = runComposeUiTest {
        val host = SaveRestoreHost()
        renderRestorable(host)
        waitForIdle()
        send(5)
        assertEquals(16.dp, top(5))
        onNodeWithTag(SCREEN).performScrollToIndex(30)
        waitForIdle()
        assertEquals(16.dp, top(30))

        host.saveAndRestore(this)

        assertEquals(16.dp, top(30), "the restored position stayed where it was saved")
        assertEquals(1, handled.size, "the request was reported once")
    }

    @Test
    fun `a user drag while a request waits is not fought`() = runComposeUiTest {
        renderList()
        waitForIdle()
        send(100)
        assertTrue(handled.isEmpty())

        onNodeWithTag(SCREEN).performTouchInput {
            swipeUp(startY = centerY, endY = centerY - 120f, durationMillis = 1_000)
        }
        waitForIdle()

        assertEquals(1, handled.size, "the pending request was dropped for the user's drag")
        val draggedTop = top(2)

        items = items.toMutableList().apply {
            removeAt(20)
            add(20, Row(100))
        }
        waitForIdle()

        assertEquals(draggedTop, top(2), "the row arriving later did not move the user's view")
        assertEquals(1, handled.size)
    }

    @Test
    fun `a waiting request on a grid scrolls when the cell arrives`() = runComposeUiTest {
        renderGrid(staggered = false)
        waitForIdle()
        send(100)
        assertTrue(handled.isEmpty())

        items = items.toMutableList().apply {
            removeAt(6)
            add(6, Row(100))
        }
        waitForIdle()

        assertEquals(16.dp, top(100), "the grid scrolled to the newly arrived cell")
        assertEquals(listOf(request), handled)
    }

    @Test
    fun `a waiting request on a staggered grid scrolls when the cell arrives`() = runComposeUiTest {
        renderGrid(staggered = true)
        waitForIdle()
        send(100)
        assertTrue(handled.isEmpty())

        items = items.toMutableList().apply {
            removeAt(6)
            add(6, Row(100))
        }
        waitForIdle()

        assertEquals(16.dp, top(100), "the staggered grid scrolled to the newly arrived cell")
        assertEquals(listOf(request), handled)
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
