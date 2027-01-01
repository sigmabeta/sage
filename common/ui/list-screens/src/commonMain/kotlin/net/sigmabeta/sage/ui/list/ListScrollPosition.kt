package net.sigmabeta.sage.ui.list

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.staggeredgrid.LazyStaggeredGridState
import androidx.compose.foundation.lazy.staggeredgrid.rememberLazyStaggeredGridState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow

/** One composed list's claim on a [ListScrollPosition]. */
internal class ListScrollPositionOwner {
    internal var waiting: Boolean = true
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
 * A list with too few rows to reach the held place keeps it and does not write the clamped one, so
 * loading, error or short first pages never overwrite it. It goes to the held place once enough rows
 * arrive, or until a user scroll or carried-out request ends the wait.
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

/** A staggered grid state starting at [position] when given, without restoring a saved position. */
@Composable
internal fun rememberStaggeredGridStateFor(position: ListScrollPosition?): LazyStaggeredGridState =
    if (position == null) {
        rememberLazyStaggeredGridState()
    } else {
        remember(position) {
            LazyStaggeredGridState(position.firstVisibleItemIndex, position.firstVisibleItemScrollOffset)
        }
    }

/**
 * Applies [position]'s held place once [itemCount] rows reach it, watches for a user scroll that ends
 * the wait, and writes the list's position to [position] while [owner] owns it.
 */
@Composable
internal fun ListScrollPositionEffect(
    position: ListScrollPosition?,
    owner: ListScrollPositionOwner?,
    itemCount: Int,
    index: () -> Int,
    offset: () -> Int,
    requestScrollTo: (Int, Int) -> Unit,
    isScrollInProgress: () -> Boolean,
) {
    if (position == null || owner == null) return
    SideEffect {
        if (position.isOwner(owner) && owner.waiting && itemCount > position.firstVisibleItemIndex) {
            requestScrollTo(position.firstVisibleItemIndex, position.firstVisibleItemScrollOffset)
            position.finishWaiting(owner)
        }
    }
    LaunchedEffect(position, owner) {
        snapshotFlow { isScrollInProgress() }
            .collect { if (it) position.finishWaiting(owner) }
    }
    LaunchedEffect(position, owner) {
        snapshotFlow { index() to offset() }
            .collect { (first, scrollOffset) -> position.write(owner, first, scrollOffset) }
    }
}

/** Ends the wait for [owner] when both the position and its owner are present. */
internal fun ListScrollPosition?.finishWaitingFor(owner: ListScrollPositionOwner?) {
    if (this != null && owner != null) finishWaiting(owner)
}
