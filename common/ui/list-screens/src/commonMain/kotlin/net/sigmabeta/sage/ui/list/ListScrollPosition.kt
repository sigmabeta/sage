package net.sigmabeta.sage.ui.list

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.NonRestartableComposable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.layout
import kotlinx.coroutines.flow.filterNotNull
import net.sigmabeta.sage.components.ListModel

/** One composed list's claim on a [ListScrollPosition]. */
internal class ListScrollPositionOwner {
    /** True until this list has shown the held place, the user scrolled it or a request moved it. */
    internal var waiting: Boolean by mutableStateOf(true)
}

/**
 * A list or grid position a caller owns and passes to a screen.
 *
 * It holds the first visible row's index and its scroll offset, not a `LazyListState` or
 * `LazyGridState`, so one position can drive the leaving and the arriving list during a swap. A list
 * composed with it starts there on its first layout, ignoring the screen's own saved position, and
 * writes its position back as it scrolls. Lists that share one position keep it in order of arrival:
 * the latest still composed one owns it, and when it leaves, the one before owns it again.
 *
 * A list waits until a layout shows the held place: loading rows, an error row or a short page may be
 * too few to scroll that far. While it waits it writes nothing, and it applies the place again each time
 * its rows change, so it gets there with the first rows that reach. A user scroll or a carried-out scroll
 * request ends the wait early. Once the wait has ended, the list writes whatever it shows: a refresh that
 * swaps its content for a few loading rows then does write the clamped place.
 */
@Stable
class ListScrollPosition(
    initialFirstVisibleItemIndex: Int = 0,
    initialFirstVisibleItemScrollOffset: Int = 0,
) {
    /** The first visible row's index. */
    var firstVisibleItemIndex: Int by mutableIntStateOf(initialFirstVisibleItemIndex)
        private set

    /** The first visible row's scroll offset. */
    var firstVisibleItemScrollOffset: Int by mutableIntStateOf(initialFirstVisibleItemScrollOffset)
        private set

    private val owners = mutableListOf<ListScrollPositionOwner>()

    internal fun claim(): ListScrollPositionOwner =
        ListScrollPositionOwner().also { owners += it }

    internal fun release(owner: ListScrollPositionOwner) {
        owners.remove(owner)
    }

    internal fun isOwner(owner: ListScrollPositionOwner): Boolean = owners.lastOrNull() === owner

    internal fun finishWaiting(owner: ListScrollPositionOwner) {
        owner.waiting = false
    }

    internal fun write(owner: ListScrollPositionOwner, index: Int, offset: Int) {
        if (owners.lastOrNull() !== owner || owner.waiting) return
        firstVisibleItemIndex = index
        firstVisibleItemScrollOffset = offset
    }
}

/** Claims [position] for this composition, releasing it when the list leaves composition. */
@Composable
internal fun rememberListScrollPositionOwner(position: ListScrollPosition?): ListScrollPositionOwner? {
    if (position == null) return null
    val owner = remember(position) { position.claim() }
    DisposableEffect(position, owner) {
        onDispose { position.release(owner) }
    }
    return owner
}

/** A list state starting at [position] when given, without restoring the screen's saved position. */
@Composable
internal fun rememberListStateFor(position: ListScrollPosition?): LazyListState =
    if (position == null) {
        rememberLazyListState()
    } else {
        remember(position) {
            LazyListState(position.firstVisibleItemIndex, position.firstVisibleItemScrollOffset)
        }
    }

/** A grid state starting at [position] when given, without restoring the screen's saved position. */
@Composable
internal fun rememberGridStateFor(position: ListScrollPosition?): LazyGridState =
    if (position == null) {
        rememberLazyGridState()
    } else {
        remember(position) {
            LazyGridState(position.firstVisibleItemIndex, position.firstVisibleItemScrollOffset)
        }
    }

/** The slice of a lazy-scroll state that a [ListScrollPosition] needs, for a list or a regular grid. */
internal interface ListScrollPositionLazyState {
    val isScrollInProgress: Boolean
    val firstVisibleItemIndex: Int
    val firstVisibleItemScrollOffset: Int

    /**
     * True when the last layout has the row at [index] first, scrolled by [offset]. In a grid the row may be
     * anywhere in the first line.
     */
    fun isShowing(index: Int, offset: Int): Boolean

    /** Puts the row at [index] at the top of the viewport, scrolled by [offset], on the next measure. */
    fun requestScrollToItem(index: Int, offset: Int)
}

internal fun LazyListState.asListScrollPositionState() = object : ListScrollPositionLazyState {
    private val state = this@asListScrollPositionState
    override val isScrollInProgress get() = state.isScrollInProgress
    override val firstVisibleItemIndex get() = state.firstVisibleItemIndex
    override val firstVisibleItemScrollOffset get() = state.firstVisibleItemScrollOffset

    // An empty list keeps the index it was asked for, so the row itself must be there too.
    override fun isShowing(index: Int, offset: Int): Boolean =
        state.firstVisibleItemIndex == index &&
            state.firstVisibleItemScrollOffset == offset &&
            state.layoutInfo.visibleItemsInfo.any { it.index == index }

    override fun requestScrollToItem(index: Int, offset: Int) = state.requestScrollToItem(index, offset)
}

internal fun LazyGridState.asListScrollPositionState() = object : ListScrollPositionLazyState {
    private val state = this@asListScrollPositionState
    override val isScrollInProgress get() = state.isScrollInProgress
    override val firstVisibleItemIndex get() = state.firstVisibleItemIndex
    override val firstVisibleItemScrollOffset get() = state.firstVisibleItemScrollOffset

    override fun isShowing(index: Int, offset: Int): Boolean {
        val items = state.layoutInfo.visibleItemsInfo
        val held = items.firstOrNull { it.index == index }
        val first = items.firstOrNull { it.index == state.firstVisibleItemIndex }
        return held != null && held.row == first?.row && state.firstVisibleItemScrollOffset == offset
    }

    override fun requestScrollToItem(index: Int, offset: Int) = state.requestScrollToItem(index, offset)
}

/**
 * While [owner] waits, applies [position]'s held place again whenever [rows] change; a user scroll ends the
 * wait. After it, writes the list's place to [position] while [owner] owns it. [endWaitWhenShown] on the lazy
 * container ends the wait once the place is shown.
 *
 * The place is applied in a [SideEffect], before the new rows are first measured. Call this after the
 * effects that also scroll when rows change, so that the held place wins over them, and before
 * [ScrollToRowEffect], so that a waiting request wins over the held place. [requestSignal] hears of each
 * move, as it does of a request's.
 *
 * It is [NonRestartableComposable] so that Compose cannot skip it for rows that equal the old ones.
 */
@Composable
@NonRestartableComposable
internal fun ListScrollPositionEffect(
    position: ListScrollPosition?,
    owner: ListScrollPositionOwner?,
    scrollState: ListScrollPositionLazyState,
    rows: List<ListModel>,
    requestSignal: ScrollRequestSignal? = null,
) {
    if (position == null || owner == null) return
    // The list state starts at the held place, so the first rows need no request.
    val applied = remember(owner) { AppliedRows(rows) }
    SideEffect {
        val isChanged = applied.rows !== rows
        applied.rows = rows
        // Requesting a place would stop a scroll in progress, which ends the wait anyway.
        if (isChanged && owner.waiting && !scrollState.isScrollInProgress) {
            scrollState.requestScrollToItem(position.firstVisibleItemIndex, position.firstVisibleItemScrollOffset)
            requestSignal?.onMoved()
        }
    }
    LaunchedEffect(position, owner) {
        snapshotFlow { scrollState.isScrollInProgress }
            .collect { if (it) position.finishWaiting(owner) }
    }
    LaunchedEffect(position, owner) {
        snapshotFlow {
            if (owner.waiting) null else scrollState.firstVisibleItemIndex to scrollState.firstVisibleItemScrollOffset
        }
            .filterNotNull()
            .collect { (index, offset) -> position.write(owner, index, offset) }
    }
}

/** Plain, unobserved memory of the rows the held place was last applied to. */
private class AppliedRows(var rows: List<ListModel>)

/**
 * Ends [owner]'s wait when a layout of this lazy container shows [position]'s held place. It decides right
 * after the measure, because between a request and its measure the lazy state already reports the requested
 * place. Without a [position] it adds nothing.
 */
internal fun Modifier.endWaitWhenShown(
    position: ListScrollPosition?,
    owner: ListScrollPositionOwner?,
    scrollState: ListScrollPositionLazyState,
): Modifier {
    if (position == null || owner == null) return this
    return layout { measurable, constraints ->
        val placeable = measurable.measure(constraints)
        // Unobserved, so that scrolling does not measure the container again.
        Snapshot.withoutReadObservation {
            val isShown = owner.waiting &&
                scrollState.isShowing(position.firstVisibleItemIndex, position.firstVisibleItemScrollOffset)
            if (isShown) position.finishWaiting(owner)
        }
        layout(placeable.width, placeable.height) { placeable.place(0, 0) }
    }
}

/** Ends the wait for [owner] when both the position and its owner are present. */
internal fun ListScrollPosition?.finishWaitingFor(owner: ListScrollPositionOwner?) {
    if (this != null && owner != null) finishWaiting(owner)
}
