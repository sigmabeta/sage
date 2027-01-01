package net.sigmabeta.sage.ui.list

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.collections.immutable.toImmutableList
import net.sigmabeta.sage.appcomm.ActionSink
import net.sigmabeta.sage.appcomm.SageAction
import net.sigmabeta.sage.components.EditTextListModel
import net.sigmabeta.sage.components.ListModel
import net.sigmabeta.sage.list.ListStateActual
import net.sigmabeta.sage.ui.composables.EditTextListItem
import net.sigmabeta.sage.ui.composables.SwipeToRemoveBox
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** An edit screen: fixed rows 0 to 2, then the entries from 10 on, which can be dragged and swiped away. */
@OptIn(ExperimentalTestApi::class)
class ReorderableFixedRowsTest {
    private data class Row(override val dataId: Long) : ListModel() {
        override val columns = 1
    }

    /** Applies each move and removal, as an app's view model does. */
    private class Editor(entries: List<Long>, val fixed: Int = 3) : ActionSink {
        var rows by mutableStateOf<List<ListModel>>(((0L until fixed) + entries).map(::Row))
        val reorders = mutableListOf<SageAction.Reorder>()
        val removed = mutableListOf<Long>()
        val ids get() = rows.map { it.dataId }

        override fun sendAction(action: SageAction) {
            if (action !is SageAction.Reorder) return
            reorders += action
            rows = rows.toMutableList().apply { add(action.toIndex, removeAt(action.fromIndex)) }
        }

        fun remove(id: Long) {
            removed += id
            rows = rows.filter { it.dataId != id }
        }
    }

    private fun ComposeUiTest.render(editor: Editor, height: Dp = 600.dp) = setContent {
        MaterialTheme {
            Box(Modifier.width(300.dp).height(height)) {
                ReorderableScreen(
                    state = ListStateActual(listItems = editor.rows.toImmutableList()),
                    actionSink = editor,
                    showDebug = false,
                    sideMargin = 0.dp,
                    modifier = Modifier,
                    fixedItemCount = editor.fixed,
                ) { model, sink, _, _, dragHandle, modifier, padding ->
                    val id = model.dataId
                    when {
                        model is EditTextListModel -> EditTextListItem(model, sink, modifier, padding)

                        id < FIRST_ENTRY -> RowBox(id, dragHandle)

                        else -> SwipeToRemoveBox(
                            onRemove = { editor.remove(id) },
                            modifier = Modifier.testTag("swipe-$id"),
                        ) {
                            RowBox(id, dragHandle)
                        }
                    }
                }
            }
        }
    }

    @Composable
    private fun RowBox(id: Long, dragHandle: Modifier) {
        Box(Modifier.fillMaxWidth().height(ROW_HEIGHT.dp).testTag("row-$id")) {
            Box(dragHandle.size(40.dp).testTag("handle-$id"))
        }
    }

    private fun ComposeUiTest.hold(id: Long) {
        val handle = onNodeWithTag("handle-$id").fetchSemanticsNode().boundsInRoot.center
        onRoot().performTouchInput { down(handle) }
    }

    /** Moves the held row by [rows] rows in [steps] events, a frame apart. */
    private fun ComposeUiTest.move(rows: Float, steps: Int) {
        val step = with(density) { (rows * ROW_HEIGHT).dp.toPx() } / steps
        repeat(steps) {
            onRoot().performTouchInput { moveBy(Offset(0f, step)) }
            waitForIdle()
        }
    }

    private fun ComposeUiTest.drop() {
        onRoot().performTouchInput { up() }
        waitForIdle()
    }

    private fun ComposeUiTest.place(id: Long) = onNodeWithTag("row-$id").fetchSemanticsNode().positionInRoot

    private fun ComposeUiTest.shown(editor: Editor) = editor.ids.sortedBy { place(it).y }

    @Test
    fun `an entry dragged slowly over the fixed rows lands below them`() = runComposeUiTest {
        val editor = Editor(listOf(10, 11, 12))
        render(editor)

        hold(12)
        move(rows = -4.5f, steps = 40)
        drop()

        assertEquals(listOf(SageAction.Reorder(5, 3)), editor.reorders, "counted with the fixed rows")
        assertEquals(listOf(0L, 1L, 2L, 12L, 10L, 11L), shown(editor))
    }

    @Test
    fun `the fixed rows stay where they are while an entry is held over them`() = runComposeUiTest {
        val editor = Editor(listOf(10, 11, 12))
        render(editor)
        val places = listOf(0L, 1L, 2L).map { place(it) }

        hold(10)
        repeat(30) {
            move(rows = -0.1f, steps = 1)
            assertEquals(places, listOf(0L, 1L, 2L).map { place(it) })
        }
        drop()

        assertEquals(emptyList(), editor.reorders)
        assertEquals(editor.ids, shown(editor))
    }

    @Test
    fun `an entry thrown past the others onto a fixed row lands below the fixed rows`() = runComposeUiTest {
        throwLastEntry(rows = -3f)
    }

    @Test
    fun `an entry thrown onto the first fixed row lands below the fixed rows`() = runComposeUiTest {
        throwLastEntry(rows = -5f)
    }

    /** Takes the last entry up by [rows] in one jump, over rows it is never seen above. */
    private fun ComposeUiTest.throwLastEntry(rows: Float) {
        val editor = Editor(listOf(10, 11, 12))
        render(editor)

        hold(12)
        move(rows = -0.4f, steps = 1)
        move(rows = rows + 0.4f, steps = 1)
        move(rows = -0.05f, steps = 1)
        drop()

        assertEquals(listOf(SageAction.Reorder(5, 3)), editor.reorders)
        assertEquals(listOf(0L, 1L, 2L, 12L, 10L, 11L), shown(editor))
    }

    @Test
    fun `an entry held at the top edge scrolls the list and lands below the fixed rows`() = runComposeUiTest {
        val editor = Editor((10L..40L).toList())
        render(editor)
        scrollDown(viewports = 2f / 3)
        onNodeWithTag("row-2").assertDoesNotExist()
        val id = (10L..40L).first { isBelow(it, 200.dp) }

        hold(id)
        // Up to the top edge, and then a wait for the list to scroll all the way.
        move(rows = -4f, steps = 20)
        mainClock.advanceTimeBy(20_000)
        waitForIdle()
        drop()

        assertEquals(3, editor.ids.indexOf(id), "moves ${editor.reorders}")
        assertEquals(listOf(0L, 1L, 2L), editor.ids.take(3))
        assertEquals(1, editor.reorders.size)
    }

    private fun ComposeUiTest.scrollDown(viewports: Float) {
        onRoot().performTouchInput {
            down(center)
            repeat(20) { moveBy(Offset(0f, -height * viewports / 20)) }
            advanceEventTime(1_000)
            up()
        }
        waitForIdle()
    }

    private fun ComposeUiTest.isBelow(id: Long, top: Dp): Boolean {
        val node = onAllNodes(hasTestTag("row-$id")).fetchSemanticsNodes().firstOrNull()
        return node != null && node.positionInRoot.y > with(density) { top.toPx() }
    }

    @Test
    fun `an entry below fixed rows taller than the screen is not lost`() = runComposeUiTest {
        val editor = Editor((10L..30L).toList(), fixed = 8)
        render(editor, height = 300.dp)
        scrollDown(viewports = 4f / 3)
        val id = (10L..30L).first { isBelow(it, 150.dp) }

        hold(id)
        move(rows = -3f, steps = 20)
        mainClock.advanceTimeBy(20_000)
        waitForIdle()
        drop()

        assertEquals(8, editor.ids.indexOf(id), "moves ${editor.reorders}")
        assertEquals((0L..7L).toList(), editor.ids.take(8))
    }

    @Test
    fun `a fixed row cannot be dragged`() = runComposeUiTest {
        val editor = Editor(listOf(10, 11, 12))
        render(editor)

        hold(2)
        move(rows = 2f, steps = 20)
        drop()

        assertEquals(emptyList(), editor.reorders)
        assertEquals(editor.ids, shown(editor))
    }

    @Test
    fun `entries still move among themselves below the fixed rows`() = runComposeUiTest {
        val editor = Editor(listOf(10, 11, 12))
        render(editor)

        hold(10)
        move(rows = -1f, steps = 10)
        move(rows = 2f, steps = 20)
        drop()

        assertEquals(listOf(SageAction.Reorder(3, 4)), editor.reorders)
        assertEquals(listOf(0L, 1L, 2L, 11L, 10L, 12L), shown(editor))
    }

    @Test
    fun `a fixed row that turns into an edit field keeps its text and stays in place`() = runComposeUiTest {
        val editor = Editor(listOf(10, 11, 12))
        render(editor)
        editor.rows = editor.rows.toMutableList().apply {
            set(1, EditTextListModel(id = 5, hint = "Name", initialText = "Old", submitLabel = "Save"))
        }
        waitForIdle()
        onNode(hasSetTextAction()).performTextReplacement("New")

        hold(12)
        move(rows = -6f, steps = 50)
        drop()

        assertEquals(listOf(0L, 5L, 2L, 12L, 10L, 11L), editor.ids)
        assertEquals(listOf(SageAction.Reorder(5, 3)), editor.reorders)
        onNode(hasSetTextAction()).assertTextEquals("New")
        assertTrue(place(0).y < place(2).y && place(2).y < place(12).y)

        // Back to a plain row, which an entry still can't pass.
        editor.rows = listOf(0L, 1L, 2L, 12L, 10L, 11L).map(::Row)
        waitForIdle()
        hold(12)
        move(rows = -2f, steps = 20)
        drop()
        assertEquals(listOf(0L, 1L, 2L, 12L, 10L, 11L), shown(editor))
    }

    @Test
    fun `an entry put back after a swipe is in place and can be swiped and dragged again`() = runComposeUiTest {
        val editor = Editor(listOf(10, 11, 12))
        val start = editor.rows
        render(editor)

        repeat(3) { round ->
            swipeAway(11)
            assertEquals(List(round + 1) { 11L }, editor.removed)
            mainClock.advanceTimeBy(round * 2_000L)
            editor.rows = start
            waitForIdle()
            mainClock.advanceTimeBy(2_000)
            assertEquals(0f, place(11).x, 0.5f, "left edge after removal ${round + 1}")
            assertEquals(editor.ids, shown(editor))
        }

        hold(11)
        move(rows = -1f, steps = 10)
        drop()
        assertEquals(listOf(SageAction.Reorder(4, 3)), editor.reorders)
    }

    private fun ComposeUiTest.swipeAway(id: Long) {
        onNodeWithTag("swipe-$id").performTouchInput {
            down(Offset(width - 1f, centerY))
            repeat(10) {
                advanceEventTime(100)
                moveBy(Offset(-width * 0.09f, 0f))
            }
            advanceEventTime(1_000)
            up()
        }
        waitForIdle()
    }

    private companion object {
        const val ROW_HEIGHT = 60
        const val FIRST_ENTRY = 10L
    }
}
