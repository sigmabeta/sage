package net.sigmabeta.sage.ui.list

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.dp
import kotlinx.collections.immutable.toImmutableList
import net.sigmabeta.sage.appcomm.ActionSink
import net.sigmabeta.sage.appcomm.SageAction
import net.sigmabeta.sage.components.ListModel
import net.sigmabeta.sage.list.ListStateActual
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@OptIn(ExperimentalTestApi::class)
class ReorderableScreenTest {
    private class Row(override val dataId: Long) : ListModel() {
        override val columns = 1
    }

    private class Harness(ids: List<Long>) {
        val actions = mutableListOf<SageAction>()
        val sink = ActionSink { actions += it }
        var state by mutableStateOf(stateOf(ids))
        val reorders get() = actions.filterIsInstance<SageAction.Reorder>()
    }

    private companion object {
        fun stateOf(ids: List<Long>) = ListStateActual(
            listItems = ids.map { Row(it) }.toImmutableList(),
        )

        const val ROW_HEIGHT = 60
    }

    private fun ComposeUiTest.render(harness: Harness) {
        setContent {
            Box(Modifier.width(300.dp).height(600.dp)) {
                ReorderableScreen(
                    state = harness.state,
                    actionSink = harness.sink,
                    showDebug = false,
                    sideMargin = 0.dp,
                    modifier = Modifier,
                ) { model, _, _, _, dragHandle, _, _ ->
                    Box(Modifier.fillMaxWidth().height(ROW_HEIGHT.dp).testTag("row-${model.dataId}")) {
                        Box(
                            dragHandle
                                .size(40.dp)
                                .background(Color.Gray)
                                .testTag("handle-${model.dataId}"),
                        )
                    }
                }
            }
        }
    }

    private fun ComposeUiTest.dragBy(id: Long, dy: Float, release: Boolean = true) {
        onNodeWithTag("handle-$id").performTouchInput {
            down(center)
            // Several small moves: the drag recogniser needs to cross touch slop before it claims the gesture.
            repeat(10) { moveBy(Offset(0f, dy / 10f)) }
            if (release) up()
        }
        if (!release) cancelTouch()
        waitForIdle()
    }

    private fun ComposeUiTest.px(dp: Float) = with(density) { dp.dp.toPx() }

    private fun ComposeUiTest.rowTop(id: Long) = onNodeWithTag("row-$id").fetchSemanticsNode().boundsInRoot.top

    @Test
    fun `dragging a row past its neighbour sends exactly one Reorder with from and to`() = runComposeUiTest {
        val harness = Harness(listOf(0, 1, 2, 3))
        render(harness)

        dragBy(0, dy = px(1.5f * ROW_HEIGHT))

        assertEquals(1, harness.reorders.size, "one net action, not one per swap")
        val reorder = harness.reorders.single()
        assertEquals(0, reorder.fromIndex)
        assertTrue(reorder.toIndex > 0, "moved down")
    }

    @Test
    fun `a drag that ends where it started sends no Reorder`() = runComposeUiTest {
        val harness = Harness(listOf(0, 1, 2, 3))
        render(harness)

        onNodeWithTag("handle-1").performTouchInput {
            down(center)
            repeat(5) { moveBy(Offset(0f, 2f)) }
            up()
        }
        waitForIdle()

        assertEquals(emptyList(), harness.reorders)
    }

    @Test
    fun `a drag there and back to the start sends no Reorder`() = runComposeUiTest {
        val harness = Harness(listOf(0, 1, 2, 3))
        render(harness)
        val distance = px(1.5f * ROW_HEIGHT)

        onNodeWithTag("handle-0").performTouchInput {
            down(center)
            repeat(10) { moveBy(Offset(0f, distance / 10f)) }
            repeat(10) { moveBy(Offset(0f, -distance / 10f)) }
            up()
        }
        waitForIdle()

        assertEquals(emptyList(), harness.reorders)
    }

    @Test
    fun `a cancelled drag sends no Reorder`() = runComposeUiTest {
        val harness = Harness(listOf(0, 1, 2, 3))
        render(harness)

        dragBy(0, dy = px(1.5f * ROW_HEIGHT), release = false)

        assertEquals(emptyList(), harness.reorders)
    }

    @Test
    fun `a cancelled drag puts the rows back and the next drag works normally`() = runComposeUiTest {
        val ids = listOf(0L, 1L, 2L, 3L)
        val harness = Harness(ids)
        render(harness)
        val tops = ids.map { rowTop(it) }

        onNodeWithTag("handle-0").performTouchInput {
            down(center)
            repeat(10) { moveBy(Offset(0f, px(1.5f * ROW_HEIGHT) / 10f)) }
        }
        waitForIdle()
        assertTrue(rowTop(1) < tops[1], "row 1 moved up as the dragged row passed it")
        cancelTouch()
        waitForIdle()
        assertEquals(tops, ids.map { rowTop(it) })

        dragBy(0, dy = px(1.5f * ROW_HEIGHT))
        assertEquals(listOf(SageAction.Reorder(0, 1)), harness.reorders)
    }

    @Test
    fun `a drag cancelled after a list change shows the new list`() = runComposeUiTest {
        val harness = Harness(listOf(0, 1, 2, 3))
        render(harness)
        val step = px(6f)
        val start = onNodeWithTag("handle-0").fetchSemanticsNode().boundsInRoot.center

        onRoot().performTouchInput {
            down(start)
            repeat(15) { moveBy(Offset(0f, step)) }
        }
        waitForIdle()
        val changed = listOf(9L, 0L, 1L, 2L, 3L)
        harness.state = stateOf(changed)
        waitForIdle()
        onRoot().performTouchInput { repeat(15) { moveBy(Offset(0f, step)) } }
        waitForIdle()
        cancelTouch()
        waitForIdle()

        assertEquals(emptyList(), harness.reorders)
        assertEquals(changed, changed.sortedBy { rowTop(it) })
    }

    @Test
    fun `the reducer re-emitting the order is rendered`() = runComposeUiTest {
        val harness = Harness(listOf(0, 1, 2))
        render(harness)

        harness.state = stateOf(listOf(2, 0, 1))
        waitForIdle()

        assertTrue(rowTop(2) < rowTop(0))
        assertTrue(rowTop(0) < rowTop(1))
    }

    @Test
    fun `the list changing during a drag shows the new list and the stale drag sends no Reorder`() = runComposeUiTest {
        val harness = Harness(listOf(0, 1, 2, 3))
        render(harness)

        onNodeWithTag("handle-0").performTouchInput {
            down(center)
            repeat(10) { moveBy(Offset(0f, px(1.5f * ROW_HEIGHT) / 10f)) }
        }
        harness.state = stateOf(listOf(1, 2, 3))
        waitForIdle()
        onNodeWithTag("handle-1").assertIsDisplayed()
        onNodeWithTag("row-0").assertDoesNotExist()
        onNodeWithTag("handle-1").performTouchInput { up() }
        waitForIdle()

        assertEquals(emptyList(), harness.reorders, "a drag whose row left the list is stale")
    }

    @Test
    fun `removing the dragged row mid-drag after it passed other rows sends no Reorder`() = runComposeUiTest {
        val harness = Harness(listOf(0, 1, 2, 3))
        render(harness)
        val topOf0 = rowTop(0)
        val topOf1 = rowTop(1)
        val distance = px(2f * ROW_HEIGHT)
        val start = onNodeWithTag("handle-2").fetchSemanticsNode().boundsInRoot.center

        onRoot().performTouchInput {
            down(start)
            repeat(10) { moveBy(Offset(0f, -distance / 10f)) }
        }
        waitForIdle()
        assertTrue(rowTop(0) > topOf0, "row 0 moved down as the dragged row passed it")
        assertTrue(rowTop(1) > topOf1, "row 1 moved down as the dragged row passed it")

        harness.state = stateOf(listOf(0, 1, 3))
        waitForIdle()
        onNodeWithTag("row-2").assertDoesNotExist()
        onRoot().performTouchInput { up() }
        waitForIdle()

        assertEquals(emptyList(), harness.reorders, "the removed row's stale drag must not move the new list")

        dragBy(0, dy = px(1.5f * ROW_HEIGHT))
        assertEquals(1, harness.reorders.size, "the next drag works from the new list")
        assertEquals(0, harness.reorders.single().fromIndex)
    }

    @Test
    fun `a single item list renders and a drag sends no Reorder`() = runComposeUiTest {
        val harness = Harness(listOf(7))
        render(harness)

        onNodeWithTag("row-7").assertIsDisplayed()
        dragBy(7, dy = px(1.5f * ROW_HEIGHT))

        assertEquals(emptyList(), harness.reorders)
    }

    @Test
    fun `an empty list renders no rows`() = runComposeUiTest {
        val harness = Harness(emptyList())
        render(harness)

        onNodeWithTag("row-0").assertDoesNotExist()
        assertEquals(emptyList(), harness.reorders)
    }
}
