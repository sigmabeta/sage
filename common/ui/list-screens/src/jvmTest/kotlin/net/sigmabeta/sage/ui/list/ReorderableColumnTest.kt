package net.sigmabeta.sage.ui.list

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.dp
import net.sigmabeta.sage.components.ListModel
import kotlin.test.Test
import kotlin.test.assertEquals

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
}
