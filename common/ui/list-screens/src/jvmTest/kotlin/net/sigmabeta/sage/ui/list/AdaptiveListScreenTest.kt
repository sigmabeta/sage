package net.sigmabeta.sage.ui.list

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.collections.immutable.toImmutableList
import net.sigmabeta.sage.appcomm.ActionSink
import net.sigmabeta.sage.components.ListModel
import net.sigmabeta.sage.list.ColumnType
import net.sigmabeta.sage.list.ListStateActual
import net.sigmabeta.sage.list.WidthClass
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

@OptIn(ExperimentalTestApi::class, ExperimentalComposeUiApi::class)
class AdaptiveListScreenTest {
    private class Row(override val dataId: Long) : ListModel() {
        override val columns = 1
    }

    private val items = (0L until 4L).map { Row(it) }
    private val sink = ActionSink { }

    private fun ComposeUiTest.render(columnType: ColumnType, widthClass: WidthClass, windowWidth: Dp = 900.dp) {
        setContent {
            Box(Modifier.width(windowWidth).height(800.dp)) {
                AdaptiveListScreen(
                    state = ListStateActual(columnType = columnType, listItems = items.toImmutableList()),
                    actionSink = sink,
                    showDebug = false,
                    widthClass = widthClass,
                    sideMargin = 0.dp,
                    modifier = Modifier,
                    itemContent = Cell,
                )
            }
        }
    }

    private fun ComposeUiTest.bounds(id: Long) =
        onNodeWithTag("row-$id").fetchSemanticsNode().boundsInRoot

    private fun ComposeUiTest.assertList() {
        assertEquals(bounds(0).left, bounds(1).left, "list rows share a left edge")
        assertTrue(bounds(1).top > bounds(0).top, "list rows stack")
    }

    private fun ComposeUiTest.assertGrid() {
        assertEquals(bounds(0).top, bounds(1).top, "grid cells in a row share a top edge")
        assertTrue(bounds(1).left > bounds(0).left, "grid cells sit side by side")
    }

    @Test
    fun `One renders a list`() = runComposeUiTest {
        render(ColumnType.One, WidthClass.EXPANDED)
        assertList()
    }

    @Test
    fun `a Regular column that fits twice renders a grid`() = runComposeUiTest {
        render(ColumnType.Regular(300), WidthClass.MEDIUM)
        assertGrid()
        assertNotEquals(bounds(0).left, bounds(1).left)
    }

    @Test
    fun `a Staggered column that fits twice renders a grid`() = runComposeUiTest {
        render(ColumnType.Staggered(300, allowHorizScroller = false), WidthClass.MEDIUM)
        assertGrid()
    }

    @Test
    fun `a Regular column that fits once renders a list`() = runComposeUiTest {
        render(ColumnType.Regular(320), WidthClass.COMPACT)
        assertList()
    }

    @Test
    fun `a column wider than the width class renders a list instead of crashing`() = runComposeUiTest {
        render(ColumnType.Regular(5000), WidthClass.COMPACT)
        assertList()
    }

    @Test
    fun `a staggered column wider than the width class renders a list`() = runComposeUiTest {
        render(ColumnType.Staggered(5000, allowHorizScroller = true), WidthClass.EXPANDED)
        assertList()
    }

    @Test
    fun `a zero width column renders a list`() = runComposeUiTest {
        render(ColumnType.Regular(0), WidthClass.EXPANDED)
        assertList()
    }

    @Test
    fun `the grid it picks is laid out exactly like GridScreen called directly`() {
        fun boundsOf(content: @Composable (ListStateActual) -> Unit) = run {
            var result: List<androidx.compose.ui.geometry.Rect> = emptyList()
            runComposeUiTest {
                val state = ListStateActual(
                    columnType = ColumnType.Staggered(300, allowHorizScroller = true),
                    listItems = items.toImmutableList(),
                )
                setContent { Box(Modifier.width(900.dp).height(800.dp)) { content(state) } }
                result = items.map { bounds(it.dataId) }
            }
            result
        }

        val adaptive = boundsOf {
            AdaptiveListScreen(it, sink, false, WidthClass.MEDIUM, 16.dp, Modifier, itemContent = Cell)
        }
        val direct = boundsOf {
            GridScreen(it, sink, false, 2, true, true, 16.dp, Modifier, itemContent = Cell)
        }
        assertEquals(direct, adaptive)
    }

    @Test
    fun `the list it picks is laid out exactly like ListScreen called directly`() {
        fun boundsOf(content: @Composable (ListStateActual) -> Unit) = run {
            var result: List<androidx.compose.ui.geometry.Rect> = emptyList()
            runComposeUiTest {
                val state = ListStateActual(listItems = items.toImmutableList())
                setContent { Box(Modifier.width(900.dp).height(800.dp)) { content(state) } }
                result = items.map { bounds(it.dataId) }
            }
            result
        }

        val adaptive = boundsOf {
            AdaptiveListScreen(it, sink, false, WidthClass.EXPANDED, 16.dp, Modifier, itemContent = Cell)
        }
        val direct = boundsOf { ListScreen(it, sink, false, 16.dp, Modifier, itemContent = Cell) }
        assertEquals(direct, adaptive)
    }

    private companion object {
        val Cell: @Composable (ListModel, ActionSink, Boolean, Modifier, PaddingValues) -> Unit =
            { model, _, _, modifier, _ ->
                Box(modifier.fillMaxWidth().height(40.dp).testTag("row-${model.dataId}"))
            }
    }
}
