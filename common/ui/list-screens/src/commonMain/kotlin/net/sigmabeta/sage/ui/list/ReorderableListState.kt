package net.sigmabeta.sage.ui.list

import androidx.compose.foundation.gestures.ScrollableState
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.runtime.toMutableStateList
import net.sigmabeta.sage.components.ListModel
import sh.calvin.reorderable.ReorderableLazyListState
import sh.calvin.reorderable.rememberReorderableLazyListState
import sh.calvin.reorderable.rememberScroller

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
    private val dragStart: MutableState<DragStart<T>?>,
    private val fixedItemCount: Int,
    /** Whether a row is being dragged that has others than the fixed rows above it. */
    private val canMoveUp: State<Boolean>,
    private val isCurrent: () -> Boolean,
    private val onReorder: (from: Int, to: Int) -> Unit,
) {
    internal fun isFixed(index: Int): Boolean = index < fixedItemCount

    /**
     * Whether the dragged row moves when it is held over the row at [index]. Over a fixed row it moves to the
     * place right below them all, so that a drag that jumps onto one doesn't stop short of that place.
     */
    internal fun isDropTarget(index: Int): Boolean = !isFixed(index) || canMoveUp.value

    internal fun dragStarted(item: ListModel) {
        if (!isCurrent()) return
        dragStart.value = DragStart(item.dataId, indexInItems(item.dataId), items, order = items.toList())
    }

    /** Ends the current drag, reporting one net move through `onReorder` if the row ended elsewhere. */
    internal fun dragStopped() {
        val start = takeDragStart() ?: return
        // Another list arrived during the drag: the row's place in that one is what it moved from.
        val from = if (start.items === items) {
            start.index
        } else {
            source.indexOfFirst { it.dataId == start.dataId }
        }
        val move = netMove(from, indexInItems(start.dataId))
        if (move != null) onReorder(move.first, move.second)
    }

    /**
     * Ends the current drag without a move: the rows go back to the order they had when it started,
     * or to [source] if another list arrived since.
     */
    internal fun dragCancelled() {
        val start = takeDragStart() ?: return
        val order = if (start.items === items) start.order else source
        if (items.toList() == order) return
        // Otherwise the list would keep its first visible row in place, which may be a row that moves.
        listState.requestScrollToItem(listState.firstVisibleItemIndex, listState.firstVisibleItemScrollOffset)
        items.clear()
        items.addAll(order)
    }

    /**
     * The start of the current drag, which is over after this. A stale state gets null, and only
     * clears its own drag start, never a newer one.
     */
    private fun takeDragStart(): DragStart<T>? {
        val start = dragStart.value
        val isCurrent = isCurrent()
        if (isCurrent || start?.items === items) dragStart.value = null
        return start.takeIf { isCurrent }
    }

    private fun indexInItems(dataId: Long): Int = items.indexOfFirst { it.dataId == dataId }
}

/**
 * The row being dragged, its [index] in [items], the mirror shown when the drag started, and the
 * [order] that mirror had then.
 */
internal class DragStart<T : ListModel>(
    val dataId: Long,
    val index: Int,
    val items: List<T>,
    val order: List<T>,
)

/**
 * Remembers a [ReorderableListState] mirroring [source].
 *
 * The mirror is rebuilt whenever [source] changes, so whoever owns the order always wins over a
 * drag in progress. A completed drag calls [onReorder] once with the net `from`/`to` indices into
 * [source], the current one if it changed during the drag and still holds the dragged row; a drag
 * whose row left the list reports nothing. A cancelled drag reports nothing either, and the mirror
 * goes back to the order it had when the drag began. It does not touch [source] itself. A drag that starts
 * before the owner has applied the last move counts from the order shown.
 *
 * @param leadingItemCount how many non-reorderable rows the column places before the reorderable
 * ones (see [ReorderableColumn]'s `leadingContent`). They shift the list's own indices, which this
 * accounts for.
 * @param fixedItemCount how many rows at the start of [source] itself stay where they are: they can't be
 * dragged, and no row can be dragged onto or above them. [onReorder] counts them, as they are in [source].
 */
@Composable
fun <T : ListModel> rememberReorderableListState(
    source: List<T>,
    onReorder: (from: Int, to: Int) -> Unit,
    listState: LazyListState = rememberLazyListState(),
    leadingItemCount: Int = 0,
    fixedItemCount: Int = 0,
): ReorderableListState<T> {
    val items = remember(source) { source.toMutableStateList() }
    val currentItems by rememberUpdatedState(items)
    val currentOnReorder by rememberUpdatedState(onReorder)
    val currentFixedItemCount by rememberUpdatedState(fixedItemCount)
    // Null when idle. It outlives a rebuild of the mirror, so a drag that spans a list change still
    // ends with one net move.
    val dragStart = remember { mutableStateOf<DragStart<T>?>(null) }
    val canMoveUp = remember {
        derivedStateOf {
            val dragged = dragStart.value
            dragged != null && currentItems.indexOfFirst { it.dataId == dragged.dataId } > currentFixedItemCount
        }
    }
    val dragScrollState = remember(listState) {
        DragScrollState(listState) { currentFixedItemCount == 0 || canMoveUp.value }
    }
    val scroller = rememberScroller(
        scrollableState = dragScrollState,
        pixelAmountProvider = { listState.layoutInfo.viewportSize.height * DRAG_SCROLL_FRACTION },
    )
    val reorderState = rememberReorderableLazyListState(listState, scroller = scroller) { from, to ->
        // The place below the fixed rows can be off screen, where the held row can't go.
        val firstPlace = leadingItemCount + fixedItemCount
        val target = to.index.coerceAtLeast(firstPlace)
        if (target == to.index || listState.layoutInfo.visibleItemsInfo.any { it.index == target }) {
            items.moveItem(itemIndexOf(from.index, leadingItemCount), itemIndexOf(target, leadingItemCount))
        }
    }
    return remember(items, listState, reorderState, fixedItemCount) {
        ReorderableListState(
            listState = listState,
            items = items,
            reorderState = reorderState,
            source = source,
            dragStart = dragStart,
            fixedItemCount = fixedItemCount,
            canMoveUp = canMoveUp,
            isCurrent = { currentItems === items },
        ) { from, to -> currentOnReorder(from, to) }
    }
}

/**
 * What a drag at the edge of the list scrolls. It doesn't scroll up when the dragged row [canMoveUp] no
 * further: that would only show more fixed rows, and tall ones would push the row off the screen, which
 * ends the drag.
 */
private class DragScrollState(
    private val listState: LazyListState,
    private val canMoveUp: () -> Boolean,
) : ScrollableState by listState {
    override val canScrollBackward: Boolean
        get() = listState.canScrollBackward && canMoveUp()
}

/** How much of the list's height a drag at its edge scrolls in a tenth of a second: the library's own default. */
private const val DRAG_SCROLL_FRACTION = 0.05f
