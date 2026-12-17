package net.sigmabeta.sage.tui

/** One row of a [TuiListState]. A non-selectable row is shown but skipped by the cursor. */
data class TuiListItem(
    val id: String,
    val label: String,
    val detail: String = "",
    val checked: Boolean? = null,
    val selectable: Boolean = true,
)

/**
 * Pure list state: items, text filter, cursor and page window.
 *
 * [cursor] is an index into [filtered] (not into the page), so moving the cursor past a page edge
 * turns [page] with it. Every movement clamps at the first and last selectable item and skips
 * non-selectable rows; an empty or completely filtered-out list has no selection and a cursor of
 * zero. [withFilter] resets the cursor to the first selectable match.
 *
 * The state is immutable and every operation returns a new value, so a caller can keep it in a
 * model, compare frames, or test a sequence of keys without a terminal.
 */
data class TuiListState(
    val items: List<TuiListItem> = emptyList(),
    val cursor: Int = 0,
    val page: Int = 0,
    val pageSize: Int = 10,
    val filter: String = "",
) {
    private val effectivePageSize: Int
        get() = pageSize.coerceAtLeast(1)

    /**
     * Every item matching [filter], before paging. A blank filter matches everything; otherwise
     * the trimmed text is matched case-insensitively against each item's label, detail and id.
     */
    fun filtered(): List<TuiListItem> {
        val needle = filter.trim()
        if (needle.isEmpty()) return items
        return items.filter { item ->
            item.label.contains(needle, ignoreCase = true) ||
                item.detail.contains(needle, ignoreCase = true) ||
                item.id.contains(needle, ignoreCase = true)
        }
    }

    /** The items on the current page of [filtered]. An out-of-range [page] clamps to the last page. */
    fun visible(): List<TuiListItem> {
        val filtered = filtered()
        if (filtered.isEmpty()) return emptyList()
        val start = currentPage(filtered.size) * effectivePageSize
        return filtered.drop(start).take(effectivePageSize)
    }

    /** The number of pages; at least one, even when nothing matches. */
    fun pageCount(): Int = pages(filtered().size)

    /** The page shown, clamped to `0 until pageCount()`. */
    fun currentPage(): Int = currentPage(filtered().size)

    /** The selected item, or null when the filtered list has no selectable item. */
    fun selected(): TuiListItem? {
        val filtered = filtered()
        val index = selectedIndex(filtered) ?: return null
        return filtered[index]
    }

    /** Moves the cursor to the previous selectable item; stays put at the top. */
    fun moveUp(): TuiListState = moveToNeighbour(step = -1)

    /** Moves the cursor to the next selectable item; stays put at the bottom. */
    fun moveDown(): TuiListState = moveToNeighbour(step = 1)

    /** Moves the cursor a page toward the start, clamped at the first selectable item. */
    fun pageUp(): TuiListState = moveByPage(direction = -1)

    /** Moves the cursor a page toward the end, clamped at the last selectable item. */
    fun pageDown(): TuiListState = moveByPage(direction = 1)

    /** Moves the cursor to the first selectable item. */
    fun moveHome(): TuiListState = moveToEdge(last = false)

    /** Moves the cursor to the last selectable item. */
    fun moveEnd(): TuiListState = moveToEdge(last = true)

    /** Replaces the filter text, resetting to the first page and its first selectable match. */
    fun withFilter(text: String): TuiListState {
        val next = copy(filter = text, cursor = 0, page = 0)
        val filtered = next.filtered()
        val first = filtered.indexOfFirst { it.selectable }
        val cursor = if (first >= 0) first else 0
        return next.copy(cursor = cursor, page = next.pageFor(cursor))
    }

    /** Replaces the items, keeping the filter and clamping the cursor to the nearest selectable row. */
    fun withItems(next: List<TuiListItem>): TuiListState {
        val updated = copy(items = next)
        val filtered = updated.filtered()
        val cursor = updated.selectedIndex(filtered) ?: 0
        return updated.copy(cursor = cursor, page = updated.pageFor(cursor))
    }

    /** Applies a navigation key; [TuiKey.ENTER], [TuiKey.ESC] and [TuiKey.QUIT] leave the state alone. */
    fun onKey(key: TuiKey): TuiListState = when (key) {
        TuiKey.UP -> moveUp()
        TuiKey.DOWN -> moveDown()
        TuiKey.PAGE_UP -> pageUp()
        TuiKey.PAGE_DOWN -> pageDown()
        TuiKey.HOME -> moveHome()
        TuiKey.END -> moveEnd()
        TuiKey.ENTER, TuiKey.ESC, TuiKey.QUIT -> this
    }

    private fun moveToNeighbour(step: Int): TuiListState {
        val filtered = filtered()
        val indices = selectableIndices(filtered)
        if (indices.isEmpty()) return copy(cursor = 0, page = 0)
        val current = selectedIndex(filtered)
        val target = if (current == null) {
            indices.first()
        } else {
            val position = indices.indexOf(current)
            indices[(position + step).coerceIn(0, indices.lastIndex)]
        }
        return normalized(target)
    }

    private fun moveByPage(direction: Int): TuiListState {
        val filtered = filtered()
        val indices = selectableIndices(filtered)
        if (indices.isEmpty()) return copy(cursor = 0, page = 0)
        val current = selectedIndex(filtered)
        val chosen = if (current == null) {
            indices.first()
        } else {
            val target = current + direction * effectivePageSize
            if (direction < 0) {
                indices.lastOrNull { it <= target } ?: indices.first()
            } else {
                indices.firstOrNull { it >= target } ?: indices.last()
            }
        }
        return normalized(chosen)
    }

    private fun moveToEdge(last: Boolean): TuiListState {
        val filtered = filtered()
        val indices = selectableIndices(filtered)
        if (indices.isEmpty()) return copy(cursor = 0, page = 0)
        return normalized(if (last) indices.last() else indices.first())
    }

    private fun normalized(index: Int): TuiListState = copy(cursor = index, page = pageFor(index))

    /**
     * The selectable index the cursor resolves to: the clamped cursor itself when it is selectable,
     * else the next selectable row, else the previous one. Null when nothing is selectable.
     */
    private fun selectedIndex(filtered: List<TuiListItem>): Int? {
        if (filtered.isEmpty()) return null
        val clamped = cursor.coerceIn(0, filtered.lastIndex)
        val forward = (clamped..filtered.lastIndex).firstOrNull { filtered[it].selectable }
        return forward ?: (clamped downTo 0).firstOrNull { filtered[it].selectable }
    }

    private fun selectableIndices(filtered: List<TuiListItem>): List<Int> =
        filtered.indices.filter { filtered[it].selectable }

    private fun pageFor(cursor: Int): Int = cursor.coerceAtLeast(0) / effectivePageSize

    private fun pages(size: Int): Int =
        if (size == 0) 1 else (size + effectivePageSize - 1) / effectivePageSize

    private fun currentPage(size: Int): Int = page.coerceIn(0, pages(size) - 1)
}
