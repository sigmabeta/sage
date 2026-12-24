package net.sigmabeta.sage.ui.list

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.runtime.toMutableStateList
import net.sigmabeta.sage.components.ListModel
import sh.calvin.reorderable.ReorderableLazyListState
import sh.calvin.reorderable.rememberReorderableLazyListState

/**
 * The state behind a [ReorderableColumn]: a local mirror of the canonical order, mutated live
 * while a row is dragged, and the bookkeeping that turns a finished drag into one net move.
 *
 * Create it with [rememberReorderableListState].
 */
@Stable
class ReorderableListState<T : ListModel> internal constructor(
    /** The scroll state of the column, hoisted so a caller can scroll or observe it. */
    val listState: LazyListState,
    /** The rows in their current, possibly mid-drag, order. */
    val items: SnapshotStateList<T>,
    internal val reorderState: ReorderableLazyListState,
    /** The list [items] was built from. */
    private val source: List<T>,
    private val dragStart: MutableState<DragStart?>,
    private val isCurrent: () -> Boolean,
    private val onReorder: (from: Int, to: Int) -> Unit,
) {

    internal fun dragStarted(item: ListModel) {
        if (!isCurrent()) return
        dragStart.value = DragStart(item.dataId, indexInItems(item.dataId), items)
    }

    /**
     * Ends the current drag, reporting one net move through `onReorder` if the row ended elsewhere.
     * A state whose mirror has been replaced does nothing, so a row removed mid-drag cannot report
     * old positions or clear a newer drag.
     */
    internal fun dragStopped() {
        if (!isCurrent()) return
        val start = dragStart.value
        dragStart.value = null
        if (start != null) {
            // Another list arrived during the drag: the row's place in that one is what it moved from.
            val from = if (start.items === items) {
                start.index
            } else {
                source.indexOfFirst { it.dataId == start.dataId }
            }
            val move = netMove(from, indexInItems(start.dataId))
            if (move != null) onReorder(move.first, move.second)
        }
    }

    private fun indexInItems(dataId: Long): Int = items.indexOfFirst { it.dataId == dataId }
}

/** The row being dragged and its [index] in [items], the mirror shown when the drag started. */
internal class DragStart(val dataId: Long, val index: Int, val items: List<ListModel>)

/**
 * Remembers a [ReorderableListState] mirroring [source].
 *
 * The mirror is rebuilt whenever [source] changes, so whoever owns the order always wins over a
 * drag in progress. A completed drag calls [onReorder] once with the net `from`/`to` indices into
 * [source], the current one if it changed during the drag and still holds the dragged row; a drag
 * whose row left the list reports nothing. It does not touch [source] itself. A drag that starts
 * before the owner has applied the last move counts from the order shown.
 *
 * @param leadingItemCount how many non-reorderable rows the column places before the reorderable
 * ones (see [ReorderableColumn]'s `leadingContent`). They shift the list's own indices, which this
 * accounts for.
 */
@Composable
fun <T : ListModel> rememberReorderableListState(
    source: List<T>,
    onReorder: (from: Int, to: Int) -> Unit,
    listState: LazyListState = rememberLazyListState(),
    leadingItemCount: Int = 0,
): ReorderableListState<T> {
    val items = remember(source) { source.toMutableStateList() }
    val currentItems by rememberUpdatedState(items)
    val currentOnReorder by rememberUpdatedState(onReorder)
    val reorderState = rememberReorderableLazyListState(listState) { from, to ->
        items.moveItem(itemIndexOf(from.index, leadingItemCount), itemIndexOf(to.index, leadingItemCount))
    }
    // Null when idle. It outlives a rebuild of the mirror, so a drag that spans a list change still
    // ends with one net move.
    val dragStart = remember { mutableStateOf<DragStart?>(null) }
    return remember(items, listState, reorderState) {
        ReorderableListState(
            listState = listState,
            items = items,
            reorderState = reorderState,
            source = source,
            dragStart = dragStart,
            isCurrent = { currentItems === items },
        ) { from, to ->
            if (currentItems === items) currentOnReorder(from, to)
        }
    }
}
