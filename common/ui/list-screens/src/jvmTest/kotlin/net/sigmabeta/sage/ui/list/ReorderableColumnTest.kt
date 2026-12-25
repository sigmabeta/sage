package net.sigmabeta.sage.ui.list

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import net.sigmabeta.sage.components.ListModel

@OptIn(ExperimentalTestApi::class)
class ReorderableColumnTest {
    private class Row(override val dataId: Long) : ListModel() {
        override val columns = 1
    }

    private fun ComposeUiTest.render(
        rows: List<Row>,
        leading: Int,
        moves: MutableList<Pair<Int, Int>>,
    ) {
        setContent {
            val state = rememberReorderableListState(
                source = rows,
                onReorder = { from, to -> moves += from to to },
                listState = rememberLazyListState(),
                leadingItemCount = leading,
            )
            Box(Modifier.width(300.dp).height(600.dp)) {
                ReorderableColumn(
                    state = state,
                    leadingContent = {
                        repeat(leading) { n ->
                            item(key = "lead-$n") { Box(Modifier.fillMaxWidth().height(60.dp)) }
                        }
                    },
                ) { row, _, dragHandle ->
                    Box(Modifier.fillMaxWidth().height(60.dp)) {
                        Box(dragHandle.size(40.dp).background(Color.Gray).testTag("handle-${row.dataId}"))
                    }
                }
            }
        }
    }

    private fun ComposeUiTest.drag(id: Long, rows: Float) {
        val distance = with(density) { (60f * rows).dp.toPx() }
        onNodeWithTag("handle-$id").performTouchInput {
            down(center)
            repeat(10) { moveBy(Offset(0f, distance / 10f)) }
            up()
        }
        waitForIdle()
    }

    @Test
    fun `with no leading rows a one row drag reports the neighbouring index`() = runComposeUiTest {
        val moves = mutableListOf<Pair<Int, Int>>()
        render((0L..3L).map(::Row), leading = 0, moves)

        drag(1, rows = 1f)

        assertEquals(listOf(1 to 2), moves)
    }

    @Test
    fun `leading rows do not shift the reported indices`() = runComposeUiTest {
        val moves = mutableListOf<Pair<Int, Int>>()
        render((0L..3L).map(::Row), leading = 1, moves)

        drag(1, rows = 1f)

        assertEquals(listOf(1 to 2), moves)
    }

    /** A list whose owner applies every reported move to it, as an app's view model does. */
    private inner class OwnedList(private val test: ComposeUiTest, ids: LongRange) {
        val moves = mutableListOf<Pair<Int, Int>>()
        var rows by mutableStateOf(ids.map(::Row))
        val order get() = rows.map { it.dataId }

        init {
            test.setContent {
                val state = rememberReorderableListState(
                    source = rows,
                    onReorder = { from, to ->
                        moves += from to to
                        rows = rows.toMutableList().apply { add(to, removeAt(from)) }
                    },
                )
                Box(Modifier.width(300.dp).height(600.dp)) {
                    ReorderableColumn(state = state) { row, _, dragHandle ->
                        Box(Modifier.fillMaxWidth().height(60.dp)) {
                            Box(dragHandle.size(40.dp).background(Color.Gray).testTag("handle-${row.dataId}"))
                        }
                    }
                }
            }
        }

        /** Drags row [id] by [rows], changing the list to [changeTo] before letting go. */
        fun dragAcross(id: Long, rows: Float, changeTo: List<Long>) {
            val distance = with(test.density) { (60f * rows).dp.toPx() }
            // On the root, whose place does not change while the row moves.
            val start = test.onNodeWithTag("handle-$id").fetchSemanticsNode().boundsInRoot.center
            test.onRoot().performTouchInput {
                down(start)
                repeat(10) { moveBy(Offset(0f, distance / 10f)) }
            }
            test.waitForIdle()
            this.rows = changeTo.map(::Row)
            test.waitForIdle()
            test.onRoot().performTouchInput { up() }
            test.waitForIdle()
        }
    }

    @Test
    fun `the same row dragged again after its move moves from where it is now`() = runComposeUiTest {
        val list = OwnedList(this, 0L..3L)

        drag(0, rows = 1f)
        assertEquals(listOf(1L, 0L, 2L, 3L), list.order)
        drag(0, rows = 1f)

        assertEquals(listOf(0 to 1, 1 to 2), list.moves)
        assertEquals(listOf(1L, 2L, 0L, 3L), list.order)
    }

    @Test
    fun `another row dragged after a move moves from where it is now`() = runComposeUiTest {
        val list = OwnedList(this, 0L..3L)

        drag(0, rows = 1f)
        drag(1, rows = 1f)

        assertEquals(listOf(0 to 1, 0 to 1), list.moves)
        assertEquals(listOf(0L, 1L, 2L, 3L), list.order)
    }

    @Test
    fun `a drag that starts before the owner applied the last move reports the shown position`() = runComposeUiTest {
        val moves = mutableListOf<Pair<Int, Int>>()
        render((0L..3L).map(::Row), leading = 0, moves)

        drag(0, rows = 1f)
        drag(0, rows = 1f)

        assertEquals(listOf(0 to 1, 1 to 2), moves)
    }

    @Test
    fun `a drag let go after a list change reports no position of the old list`() = runComposeUiTest {
        val list = OwnedList(this, 0L..3L)

        // Row 9 arrives above while row 0 is held one place down.
        list.dragAcross(id = 0, rows = 1f, changeTo = listOf(9L, 0L, 1L, 2L, 3L))

        // The new list replaces the row's own move, so there is at most one, from its new place.
        assertTrue(list.moves.size <= 1, "at most one net move: ${list.moves}")
        list.moves.forEach { (from, _) -> assertEquals(1, from, "its place in the new list") }

        // The next drag starts from the list as it is.
        val shown = list.order
        list.moves.clear()
        drag(9, rows = 1f)
        assertEquals(1, list.moves.size)
        assertEquals(shown.indexOf(9L), list.moves.single().first)
    }

    @Test
    fun `a drag continued after a list change reports the move from the new list`() = runComposeUiTest {
        val list = OwnedList(this, 0L..3L)
        val step = with(density) { 6.dp.toPx() }
        val start = onNodeWithTag("handle-0").fetchSemanticsNode().boundsInRoot.center
        onRoot().performTouchInput {
            down(start)
            repeat(5) { moveBy(Offset(0f, step)) }
        }
        waitForIdle()
        list.rows = listOf(9L, 0L, 1L, 2L, 3L).map(::Row)
        waitForIdle()
        onRoot().performTouchInput {
            repeat(20) { moveBy(Offset(0f, step)) }
            up()
        }
        waitForIdle()

        val (from, to) = list.moves.single()
        assertEquals(1, from, "row 0's place in the new list")
        assertTrue(to > 1, "it moved down, to $to")
        assertEquals(to, list.order.indexOf(0L))
    }

    /** Rows 0 to 39 under [modifier], recording the moves and the haptic ticks. */
    private class LongList(test: ComposeUiTest, modifier: Modifier = Modifier, private val rowHeight: Dp = 60.dp) {
        val moves = mutableListOf<Pair<Int, Int>>()
        val dragging = mutableMapOf<Long, Boolean>()
        var ticks = 0
        var isShown by mutableStateOf(true)
        val listState = LazyListState()

        init {
            val rows = (0L..39L).map(::Row)
            val haptic = object : HapticFeedback {
                override fun performHapticFeedback(hapticFeedbackType: HapticFeedbackType) {
                    ticks++
                }
            }
            test.setContent {
                CompositionLocalProvider(LocalHapticFeedback provides haptic) {
                    val state = rememberReorderableListState(rows, { from, to -> moves += from to to }, listState)
                    Box(modifier.width(300.dp).height(600.dp)) {
                        if (isShown) {
                            ReorderableColumn(state = state) { row, isDragging, dragHandle ->
                                SideEffect { dragging[row.dataId] = isDragging }
                                Box(Modifier.fillMaxWidth().height(rowHeight)) {
                                    Box(dragHandle.size(40.dp).testTag("handle-${row.dataId}"))
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    /** Drags row 0 past row 1 and holds it there. */
    private fun ComposeUiTest.holdRow0PastRow1() {
        val step = with(density) { 9.dp.toPx() }
        val start = onNodeWithTag("handle-0").fetchSemanticsNode().boundsInRoot.center
        onRoot().performTouchInput {
            down(start)
            repeat(10) { moveBy(Offset(0f, step)) }
        }
        waitForIdle()
    }

    @Test
    fun `a drop ticks and a cancel does not`() = runComposeUiTest {
        val list = LongList(this)

        holdRow0PastRow1()
        assertEquals(1, list.ticks, "pickup")
        cancelTouch()
        waitForIdle()
        assertEquals(1, list.ticks, "cancel")
        assertEquals(emptyList(), list.moves)

        holdRow0PastRow1()
        onRoot().performTouchInput { up() }
        waitForIdle()
        assertEquals(3, list.ticks, "pickup and drop")
        assertEquals(listOf(0 to 1), list.moves)
    }

    @Test
    fun `a drag whose pointer another gesture takes sends no move`() = runComposeUiTest {
        var takesPointer = false
        val list = LongList(
            this,
            Modifier.pointerInput(Unit) {
                awaitPointerEventScope {
                    while (true) {
                        val event = awaitPointerEvent(PointerEventPass.Initial)
                        if (takesPointer) event.changes.forEach { it.consume() }
                    }
                }
            },
        )

        holdRow0PastRow1()
        takesPointer = true
        onRoot().performTouchInput { up() }
        waitForIdle()

        assertEquals(emptyList(), list.moves)
    }

    @Test
    fun `a drag whose handle scrolls out of view keeps its move`() = runComposeUiTest {
        val list = LongList(this)

        holdRow0PastRow1()
        runOnUiThread { list.listState.requestScrollToItem(25) }
        waitForIdle()
        onNodeWithTag("handle-0").assertDoesNotExist()
        onRoot().performTouchInput { up() }
        waitForIdle()

        assertEquals(listOf(0 to 1), list.moves)
    }

    @Test
    fun `a drag whose list leaves the screen sends no move`() = runComposeUiTest {
        val list = LongList(this)

        holdRow0PastRow1()
        list.isShown = false
        waitForIdle()
        onRoot().performTouchInput { up() }
        waitForIdle()

        assertEquals(emptyList(), list.moves)
    }

    @Test
    fun `a release outside the handle and the window sends the move`() = runComposeUiTest {
        val list = LongList(this)

        holdRow0PastRow1()
        onRoot().performTouchInput {
            moveBy(Offset(-width.toFloat(), 0f))
            up()
        }
        waitForIdle()

        assertEquals(listOf(0 to 1), list.moves)
    }

    @Test
    fun `a second finger on the handle takes the drag over until it lifts`() = runComposeUiTest {
        val list = LongList(this)

        holdRow0PastRow1()
        val handle = onNodeWithTag("handle-0").fetchSemanticsNode().boundsInRoot.center
        onRoot().performTouchInput {
            down(1, handle)
            up(0)
        }
        waitForIdle()
        assertEquals(emptyList(), list.moves, "still held")
        onRoot().performTouchInput { up(1) }
        waitForIdle()

        assertEquals(listOf(0 to 1), list.moves)
    }

    private class QuickGrab(val list: LongList, val pickupTicks: Int, val offsetAtRelease: Int, val hiddenBy: Int)

    private fun ComposeUiTest.quickGrabHalfHiddenRow(cancel: Boolean): QuickGrab {
        val list = LongList(this)
        val hiddenBy = with(density) { 15.dp.toPx() }.toInt()
        runOnUiThread { list.listState.requestScrollToItem(0, hiddenBy) }
        waitForIdle()
        val handle = onNodeWithTag("handle-0").fetchSemanticsNode().boundsInRoot
        val moveBy = with(density) { 30.dp.toPx() }
        mainClock.autoAdvance = false
        onRoot().performTouchInput {
            down(handle.center)
            moveBy(Offset(0f, moveBy))
        }
        repeat(2) { mainClock.advanceTimeByFrame() }
        val pickupTicks = list.ticks
        val offsetAtRelease = list.listState.firstVisibleItemScrollOffset
        if (cancel) cancelTouch() else onRoot().performTouchInput { up() }
        mainClock.autoAdvance = true
        waitForIdle()
        return QuickGrab(list, pickupTicks, offsetAtRelease, hiddenBy)
    }

    @Test
    fun `a release while a half hidden row scrolls into view does not leave it dragged`() = runComposeUiTest {
        val grab = quickGrabHalfHiddenRow(cancel = false)

        assertEquals(1, grab.pickupTicks, "drag pickup")
        assertTrue(
            grab.offsetAtRelease in 1 until grab.hiddenBy,
            "release landed mid-scroll at offset ${grab.offsetAtRelease} of ${grab.hiddenBy}",
        )
        assertEquals(0, grab.list.listState.firstVisibleItemScrollOffset, "the scroll into view finished")
        assertEquals(emptyList(), grab.list.dragging.filterValues { it }.keys.toList(), "no row stays lifted")
        drag(1, rows = 1f)
        assertEquals(listOf(1 to 2), grab.list.moves, "another row drags normally and sends one move")
    }

    @Test
    fun `a cancel while a half hidden row scrolls into view does not leave it dragged`() = runComposeUiTest {
        val grab = quickGrabHalfHiddenRow(cancel = true)

        assertEquals(1, grab.pickupTicks, "drag pickup")
        assertTrue(
            grab.offsetAtRelease in 1 until grab.hiddenBy,
            "cancel landed mid-scroll at offset ${grab.offsetAtRelease} of ${grab.hiddenBy}",
        )
        assertEquals(0, grab.list.listState.firstVisibleItemScrollOffset, "the scroll into view finished")
        assertEquals(emptyList(), grab.list.dragging.filterValues { it }.keys.toList(), "no row stays lifted")
        drag(1, rows = 1f)
        assertEquals(listOf(1 to 2), grab.list.moves, "another row drags normally and sends one move")
    }

    private class PartialTopDrag(val list: LongList, val hiddenBy: Int)

    /** Holds row 1 in row 0's slot while the list is scrolled so the top slot is partly above the edge. */
    private fun ComposeUiTest.holdRow1AboveRow0WithPartialTop(): PartialTopDrag {
        val list = LongList(this, rowHeight = 180.dp)
        val hiddenBy = with(density) { 10.dp.toPx() }.toInt()
        runOnUiThread { list.listState.requestScrollToItem(0, hiddenBy) }
        waitForIdle()
        val handle = onNodeWithTag("handle-1").fetchSemanticsNode().boundsInRoot.center
        val distance = with(density) { 120.dp.toPx() }
        onRoot().performTouchInput {
            down(handle)
            repeat(10) { moveBy(Offset(0f, -distance / 10f)) }
        }
        waitForIdle()
        assertEquals(true, list.dragging[1], "row 1 is being dragged")
        val row1 = list.listState.layoutInfo.visibleItemsInfo.first { it.key == 1L }
        assertEquals(-hiddenBy, row1.offset, "row 1's slot is partly above the top edge")
        assertEquals(hiddenBy, list.listState.firstVisibleItemScrollOffset)
        return PartialTopDrag(list, hiddenBy)
    }

    @Test
    fun `a release of a drag whose slot ends partly above the top edge leaves the scroll alone`() = runComposeUiTest {
        val drag = holdRow1AboveRow0WithPartialTop()

        onRoot().performTouchInput { up() }
        waitForIdle()

        assertEquals(listOf(1 to 0), drag.list.moves)
        assertEquals(emptyList(), drag.list.dragging.filterValues { it }.keys.toList(), "no row stays lifted")
        assertEquals(drag.hiddenBy, drag.list.listState.firstVisibleItemScrollOffset, "the drop does not move the list")
    }

    @Test
    fun `a cancel of a drag whose slot ends partly above the top edge holds the scroll position`() = runComposeUiTest {
        val drag = holdRow1AboveRow0WithPartialTop()
        val rowHeight = with(density) { 180.dp.toPx() }.toInt()

        cancelTouch()
        waitForIdle()

        assertEquals(emptyList(), drag.list.moves)
        assertEquals(emptyList(), drag.list.dragging.filterValues { it }.keys.toList(), "no row stays lifted")
        assertEquals(drag.hiddenBy, drag.list.listState.firstVisibleItemScrollOffset, "the cancel holds the list")
        val visible = drag.list.listState.layoutInfo.visibleItemsInfo
        assertEquals(listOf(0L, 1L), visible.take(2).map { it.key }, "the order is back")
        assertEquals(listOf(-drag.hiddenBy, rowHeight - drag.hiddenBy), visible.take(2).map { it.offset })
    }
}
