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
    private val dragStart: MutableState<Pair<Long, Int>?>,
    private val onReorder: (from: Int, to: Int) -> Unit,
) {

    internal fun dragStarted(item: ListModel, index: Int) {
        dragStart.value = item.dataId to index
    }

    /** Ends the current drag, reporting one net move through `onReorder` if the row ended elsewhere. */
    internal fun dragStopped() {
        val start = dragStart.value
        dragStart.value = null
        if (start != null) {
            val move = netMove(start.second, items.indexOfFirst { it.dataId == start.first })
            if (move != null) onReorder(move.first, move.second)
        }
    }
}

/**
 * Remembers a [ReorderableListState] mirroring [source].
 *
 * The mirror is rebuilt whenever [source] changes, so whoever owns the order always wins over a
 * drag in progress. A completed drag calls [onReorder] once with the net `from`/`to` indices into
 * [source]; it does not touch [source] itself.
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
    val currentOnReorder by rememberUpdatedState(onReorder)
    val reorderState = rememberReorderableLazyListState(listState) { from, to ->
        items.moveItem(itemIndexOf(from.index, leadingItemCount), itemIndexOf(to.index, leadingItemCount))
    }
    // (dataId, indexAtDragStart) of the row being dragged, null when idle. It outlives a rebuild of
    // the mirror, so a drag that spans a list change still ends with one net move.
    val dragStart = remember { mutableStateOf<Pair<Long, Int>?>(null) }
    return remember(items, listState, reorderState) {
        ReorderableListState(listState, items, reorderState, dragStart) { from, to -> currentOnReorder(from, to) }
    }
}
