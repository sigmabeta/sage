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
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.dp
import kotlinx.collections.immutable.toImmutableList
import net.sigmabeta.sage.appcomm.ActionSink
import net.sigmabeta.sage.appcomm.SageAction
import net.sigmabeta.sage.components.ListModel
import net.sigmabeta.sage.components.LoadingItemListModel
import net.sigmabeta.sage.components.LoadingType
import net.sigmabeta.sage.list.ColumnType
import net.sigmabeta.sage.list.ListStateActual
import net.sigmabeta.sage.list.PaginationType
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * Drives [ListScreen] and [GridScreen] through the states a paged screen goes through — loading
 * placeholders, the first page, a footer loader while a page is in flight — and counts the
 * [SageAction.LoadMoreRequested] actions they send. Rows are 40dp in an 800dp window.
 */
@OptIn(ExperimentalTestApi::class)
class PaginationEffectsTest {
    private class Row(override val dataId: Long) : ListModel() {
        override val columns = 1
    }

    private val sink = Sink()
    private var items by mutableStateOf<List<ListModel>>(placeholders)

    private class Sink : ActionSink {
        val actions = mutableListOf<SageAction>()
        val loadMoreCount get() = actions.count { it == SageAction.LoadMoreRequested }
        override fun sendAction(action: SageAction) {
            actions += action
        }
    }

    private fun state(columnType: ColumnType) = ListStateActual(
        columnType = columnType,
        listItems = items.toImmutableList(),
        paginationType = PaginationType.Standard(pageSize = PAGE),
    )

    private fun ComposeUiTest.renderList() = setContent {
        Box(Modifier.width(400.dp).height(800.dp)) {
            ListScreen(state(ColumnType.One), sink, false, 0.dp, Modifier.testTag(LIST), itemContent = Cell)
        }
    }

    private fun ComposeUiTest.renderGrid() = setContent {
        Box(Modifier.width(400.dp).height(800.dp)) {
            GridScreen(state(ColumnType.Regular(200)), sink, false, 2, false, false, 0.dp, Modifier, itemContent = Cell)
        }
    }

    /** Swaps in [next], lets the screen settle, and returns how many load-more requests that caused. */
    private fun ComposeUiTest.land(next: List<ListModel>): Int {
        val before = sink.loadMoreCount
        items = next
        waitForIdle()
        return sink.loadMoreCount - before
    }

    @Test
    fun `a first page that fits the viewport requests the next page without a scroll`() = runComposeUiTest {
        renderList()
        waitForIdle()

        assertEquals(1, land(rows(0, 5)), "the short first page asks for page 2")
    }

    @Test
    fun `a grid whose first page fits the viewport requests the next page without a scroll`() = runComposeUiTest {
        renderGrid()
        waitForIdle()

        assertEquals(1, land(rows(0, 6)), "the short first page asks for page 2")
    }

    @Test
    fun `each page that lands while the end is still in view requests the next`() = runComposeUiTest {
        renderList()
        waitForIdle()

        assertEquals(1, land(rows(0, 3)))
        assertEquals(0, land(rows(0, 3) + footerLoader), "the loader row is not a new page")
        assertEquals(1, land(rows(0, 6)), "page 2 still fits, so page 3 is requested")
    }

    @Test
    fun `a first page that overflows waits for a scroll near the end`() = runComposeUiTest {
        renderList()
        waitForIdle()

        assertEquals(0, land(rows(0, 50)), "the end of a long first page is out of view")

        val before = sink.loadMoreCount
        onNodeWithTag(LIST).performScrollToIndex(49)
        waitForIdle()
        assertEquals(1, sink.loadMoreCount - before, "scrolling to the end asks for page 2")
    }

    @Test
    fun `the end of the data does not request again and again`() = runComposeUiTest {
        renderList()
        waitForIdle()
        assertEquals(1, land(rows(0, 5)))

        // Each further request is answered with no new rows: an empty page, or a failed one. The
        // footer loader comes and goes, but the rows stay the same.
        repeat(3) {
            assertEquals(0, land(rows(0, 5) + footerLoader))
            assertEquals(0, land(rows(0, 5)), "no new rows, so no new request")
        }
    }

    private companion object {
        const val PAGE = 20
        const val LIST = "list"

        val placeholders: List<ListModel> = List(4) {
            LoadingItemListModel(LoadingType.TEXT_CAPTION, "op", loadPositionOffset = it)
        }

        val footerLoader: ListModel = LoadingItemListModel(LoadingType.TEXT_CAPTION, "op.load_more", 0)

        fun rows(from: Long, count: Int): List<ListModel> = (from until from + count).map { Row(it) }

        val Cell: @Composable (ListModel, ActionSink, Boolean, Modifier, PaddingValues) -> Unit =
            { model, _, _, modifier, _ ->
                Box(modifier.fillMaxWidth().height(40.dp).testTag("row-${model.dataId}"))
            }
    }
}
