package net.sigmabeta.sage.list

import net.sigmabeta.sage.appcomm.LCE
import net.sigmabeta.sage.components.ListModel
import net.sigmabeta.sage.components.LoadingItemListModel
import net.sigmabeta.sage.components.LoadingType
import net.sigmabeta.sage.components.NameCaptionListModel
import net.sigmabeta.sage.components.NoopListModel
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

class PagedWindowItemsTest {
    @Test
    fun `rows are mapped in order with their index`() {
        val indices = mutableListOf<Int>()
        val window = PagedWindow(content = content(11..13), start = 10)
        val items = window.toListItems(TEST_PAGINATION, OPERATION) { i, row ->
            indices += i
            row.toListModel()
        }

        assertEquals(listOf(11L, 12L, 13L), items.map { it.dataId })
        assertEquals(listOf(0, 1, 2), indices)
        assertDistinct(items)
    }

    @Test
    fun `a footer loader follows the rows while the next page is in flight`() {
        val items = PagedWindow(content = content(1..2), loadingMore = true).testItems()

        assertEquals(listOf(1L, 2L), items.filterIsInstance<NameCaptionListModel>().map { it.dataId })
        assertEquals(LoadingItemListModel(LoadingType.SQUARE, "rows.load_more", 0), items.last())
        assertDistinct(items)
    }

    @Test
    fun `a header loader precedes the rows while the previous page is in flight`() {
        val items = PagedWindow(content = content(1..2), start = 10, loadingPrevious = true).testItems()

        assertEquals(LoadingItemListModel(LoadingType.SQUARE, "rows.load_previous", 0), items.first())
        assertEquals(listOf(1L, 2L), items.drop(1).map { it.dataId })
        assertDistinct(items)
    }

    @Test
    fun `both loaders have distinct ids`() {
        val items = PagedWindow(content = content(1..2), loadingMore = true, loadingPrevious = true).testItems()

        assertEquals(4, items.size)
        assertDistinct(items)
    }

    @Test
    fun `no loader is shown when nothing is in flight`() {
        val items = PagedWindow(content = content(1..2)).testItems()

        assertTrue(items.none { it is LoadingItemListModel })
    }

    @Test
    fun `without rows there are no items and no loaders`() {
        val contents = listOf<LCE<List<Row>>>(
            LCE.Uninitialized,
            LCE.Loading(OPERATION),
            LCE.Content(emptyList()),
            LCE.Error(OPERATION, IllegalStateException("boom")),
        )

        for (content in contents) {
            val window = PagedWindow<Row>(content, loadingMore = true, loadingPrevious = true)
            assertTrue(window.testItems().isEmpty(), "$content")
        }
    }

    @Test
    fun `rows that map to one data id are emitted once`() {
        val items = PagedWindow(content = content(1..4)).toListItems(TEST_PAGINATION, OPERATION) { _, row ->
            row.copy(id = row.id / 2).toListModel()
        }

        assertEquals(listOf(0L, 1L, 2L), items.map { it.dataId })
        assertDistinct(items)
    }

    @Test
    fun `a loader whose id a row already uses is left out`() {
        val loaderId = LoadingItemListModel(LoadingType.SQUARE, "rows.load_more", 0).dataId
        val items = PagedWindow(content = LCE.Content(listOf(Row(loaderId))), loadingMore = true).testItems()

        assertIs<NameCaptionListModel>(items.single())
    }

    @Test
    fun `rows the screen leaves out are not items`() {
        val items = PagedWindow(content = content(1..4)).toListItems(TEST_PAGINATION, OPERATION) { _, row ->
            ifTrue(row.id > 2) { row.toListModel() }
        }

        assertEquals(listOf(3L, 4L), items.map { it.dataId })
        assertTrue(items.none { it is NoopListModel })
    }

    private fun assertDistinct(items: List<ListModel>) {
        assertEquals(items.size, items.distinctBy { it.dataId }.size)
        checkForDupes(items)
    }
}
