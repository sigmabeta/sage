package net.sigmabeta.sage.tui

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertSame

class TuiListStateTest {

    private fun rows(count: Int, prefix: String = "row"): List<TuiListItem> =
        (0 until count).map { TuiListItem(id = "$prefix-$it", label = "$prefix $it") }

    @Test
    fun `an empty list has no selection and ignores navigation`() {
        val state = TuiListState()

        assertEquals(emptyList(), state.visible())
        assertEquals(1, state.pageCount())
        assertEquals(0, state.currentPage())
        assertNull(state.selected())
        assertEquals(state.copy(cursor = 0, page = 0), state.moveDown())
        assertEquals(state.copy(cursor = 0, page = 0), state.pageUp())
        assertEquals(state.copy(cursor = 0, page = 0), state.moveEnd())
        assertEquals(state.copy(cursor = 0, page = 0), state.onKey(TuiKey.DOWN))
    }

    @Test
    fun `the cursor clamps at the first and last item`() {
        val state = TuiListState(items = rows(3))

        assertEquals(0, state.moveUp().cursor)
        assertEquals(1, state.moveDown().cursor)
        assertEquals(2, state.moveDown().moveDown().moveDown().cursor)
        assertEquals("row 2", state.moveEnd().selected()?.label)
        assertEquals("row 0", state.moveEnd().moveUp().moveUp().moveUp().selected()?.label)
        assertEquals(0, state.moveEnd().moveHome().cursor)
    }

    @Test
    fun `paging moves by the page size and turns pages with the cursor`() {
        val state = TuiListState(items = rows(15), pageSize = 10)

        val second = state.pageDown()
        assertEquals(10, second.cursor)
        assertEquals(1, second.page)
        assertEquals((10 until 15).map { "row $it" }, second.visible().map { it.label })

        val end = second.pageDown()
        assertEquals(14, end.cursor)
        assertEquals(1, end.page)
        assertEquals("row 14", end.selected()?.label)

        val back = end.pageUp()
        assertEquals(4, back.cursor)
        assertEquals(0, back.page)

        assertEquals(0, back.pageUp().cursor)
    }

    @Test
    fun `out-of-range page and page size are clamped`() {
        val state = TuiListState(items = rows(12), page = 99, pageSize = 5)

        assertEquals(2, state.currentPage())
        assertEquals((10 until 12).map { "row $it" }, state.visible().map { it.label })

        val single = TuiListState(items = rows(3), pageSize = 0)
        assertEquals(3, single.pageCount())
        assertEquals(1, single.visible().size)
        assertEquals(1, single.pageDown().cursor)
        assertEquals(1, single.pageDown().page)
        assertEquals(listOf("row 1"), single.pageDown().visible().map { it.label })
    }

    @Test
    fun `filtering matches label detail and id case-insensitively`() {
        val items = listOf(
            TuiListItem(id = "id-1", label = "Apple", detail = "a red fruit"),
            TuiListItem(id = "id-2", label = "Banana", detail = "Yellow fruit"),
            TuiListItem(id = "id-3", label = "Cherry", detail = "small"),
        )
        val state = TuiListState(items = items)

        assertEquals(listOf("Apple"), state.withFilter("apple").visible().map { it.label })
        assertEquals(listOf("Banana"), state.withFilter("YELLOW").visible().map { it.label })
        assertEquals(listOf("Cherry"), state.withFilter("id-3").visible().map { it.label })
        assertEquals(3, state.withFilter("   ").visible().size)
        assertEquals(items, state.withFilter("").filtered())
    }

    @Test
    fun `a filter with no matches yields an empty page and no selection`() {
        val state = TuiListState(items = rows(4)).withFilter("missing")

        assertEquals(emptyList(), state.visible())
        assertEquals(1, state.pageCount())
        assertEquals(0, state.currentPage())
        assertNull(state.selected())
        assertEquals(0, state.moveDown().cursor)
    }

    @Test
    fun `changing the filter resets the cursor and page to the first selectable match`() {
        val items = listOf(
            TuiListItem(id = "a", label = "Alpha", selectable = false),
            TuiListItem(id = "b", label = "Beta"),
            TuiListItem(id = "c", label = "Alphabet"),
        )
        val moved = TuiListState(items = items, cursor = 2, page = 1)

        val filtered = moved.withFilter("alp")
        assertEquals(1, filtered.cursor)
        assertEquals(0, filtered.page)
        assertEquals("c", filtered.selected()?.id)

        val cleared = filtered.withFilter("")
        assertEquals(1, cleared.cursor)
        assertEquals("b", cleared.selected()?.id)
        assertEquals(listOf("Alpha", "Beta", "Alphabet"), cleared.visible().map { it.label })
    }

    @Test
    fun `filtered cursor indexes are mapped into the filtered list`() {
        val items = listOf("first", "second", "third").map { TuiListItem(id = it, label = it) }
        val state = TuiListState(items = items, cursor = 2).withFilter("ir")

        assertEquals(listOf("first", "third"), state.filtered().map { it.id })
        assertEquals(0, state.cursor)
        assertEquals("first", state.selected()?.id)
        assertEquals("third", state.moveDown().moveDown().selected()?.id)
    }

    @Test
    fun `paging follows the filtered list`() {
        val items = rows(12)
        val state = TuiListState(items = items, pageSize = 5).withFilter("row")

        assertEquals(3, state.pageCount())
        assertEquals((0 until 5).map { "row $it" }, state.visible().map { it.label })

        val second = state.pageDown()
        assertEquals(5, second.cursor)
        assertEquals(1, second.page)
        assertEquals((5 until 10).map { "row $it" }, second.visible().map { it.label })

        val third = second.pageDown()
        assertEquals(10, third.cursor)
        assertEquals(2, third.page)
        assertEquals((10 until 12).map { "row $it" }, third.visible().map { it.label })
        assertEquals(11, third.pageDown().cursor)
        assertEquals(5, third.pageUp().cursor)
    }

    @Test
    fun `non-selectable rows are shown but skipped by the cursor`() {
        val items = listOf(
            TuiListItem(id = "heading", label = "GROUP", selectable = false),
            TuiListItem(id = "a", label = "A"),
            TuiListItem(id = "heading2", label = "MORE", selectable = false),
            TuiListItem(id = "b", label = "B"),
        )
        val state = TuiListState(items = items)

        assertEquals(4, state.visible().size)
        assertEquals("a", state.selected()?.id)
        assertEquals("b", state.moveDown().selected()?.id)
        assertEquals("b", state.moveDown().moveDown().selected()?.id)
        assertEquals("a", state.moveUp().selected()?.id)
        assertEquals("a", state.moveHome().selected()?.id)
        assertEquals("b", state.moveEnd().selected()?.id)
        assertEquals("a", state.withFilter("").selected()?.id)
    }

    @Test
    fun `a list with no selectable rows has no selection`() {
        val items = listOf(
            TuiListItem(id = "h1", label = "ONE", selectable = false),
            TuiListItem(id = "h2", label = "TWO", selectable = false),
        )
        val state = TuiListState(items = items)

        assertNull(state.selected())
        assertEquals(0, state.moveDown().cursor)
        assertEquals(0, state.moveEnd().cursor)
        assertEquals(0, state.withFilter("").cursor)
    }

    @Test
    fun `replacing items keeps the filter and clamps the cursor`() {
        val start = TuiListState(
            items = listOf(TuiListItem("a", "Alpha"), TuiListItem("b", "Beta"), TuiListItem("c", "Alphabet")),
            cursor = 2,
            filter = "alp",
        )
        val shrunk = start.withItems(
            listOf(TuiListItem("a", "Alpha"), TuiListItem("d", "Gamma")),
        )

        assertEquals("alp", shrunk.filter)
        assertEquals("a", shrunk.selected()?.id)
        assertEquals(0, shrunk.cursor)

        val grown = start.withItems(start.items + TuiListItem("e", "Alpine"))
        assertEquals(2, grown.cursor)
        assertEquals("e", grown.selected()?.id)
        assertEquals(1, grown.pageCount())
    }

    @Test
    fun `checked and detail fields are carried on the item`() {
        val item = TuiListItem(id = "x", label = "X", detail = "up", checked = true)
        val state = TuiListState(items = listOf(item))

        assertSame(item, state.selected())
        assertEquals("up", state.selected()?.detail)
        assertEquals(true, state.selected()?.checked)
    }

    @Test
    fun `onKey dispatches navigation and leaves action keys alone`() {
        val state = TuiListState(items = rows(12), pageSize = 5)

        assertEquals(1, state.onKey(TuiKey.DOWN).cursor)
        assertEquals(0, state.onKey(TuiKey.DOWN).onKey(TuiKey.UP).cursor)
        assertEquals(5, state.onKey(TuiKey.PAGE_DOWN).cursor)
        assertEquals(0, state.onKey(TuiKey.PAGE_DOWN).onKey(TuiKey.PAGE_UP).cursor)
        assertEquals(11, state.onKey(TuiKey.END).cursor)
        assertEquals(0, state.onKey(TuiKey.END).onKey(TuiKey.HOME).cursor)
        assertEquals(state, state.onKey(TuiKey.ENTER))
        assertEquals(state, state.onKey(TuiKey.ESC))
        assertEquals(state, state.onKey(TuiKey.QUIT))
    }
}
