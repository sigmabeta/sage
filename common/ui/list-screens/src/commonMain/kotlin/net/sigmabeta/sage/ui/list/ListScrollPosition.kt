package net.sigmabeta.sage.ui.list

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.staggeredgrid.LazyStaggeredGridState
import androidx.compose.foundation.lazy.staggeredgrid.rememberLazyStaggeredGridState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow

/**
 * A list or grid position a caller owns and passes to a screen.
 *
 * It holds the first visible row's index and its scroll offset, not a `LazyListState` or
 * `LazyGridState`, so one position can drive the leaving and the arriving list during a swap. A list
 * composed with it starts there on its first layout, ignoring the screen's own saved position, and
 * writes its position back as it scrolls. When two lists share one position, the one that enters
 * composition last owns it and the one before stops writing.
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

    private var owner: Any? = null

    internal fun claim(): Any = Any().also { owner = it }

    internal fun write(owner: Any, index: Int, offset: Int) {
        if (this.owner !== owner) return
        firstVisibleItemIndex = index
        firstVisibleItemScrollOffset = offset
    }
}

/** Claims [position] for this composition, so a list that arrives last owns it. */
@Composable
internal fun rememberListScrollPositionOwner(position: ListScrollPosition?): Any? =
    if (position == null) null else remember(position) { position.claim() }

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

/** Writes the list state's position to [position] while [owner] still owns it. */
@Composable
internal fun ListScrollPositionEffect(
    position: ListScrollPosition?,
    owner: Any?,
    index: () -> Int,
    offset: () -> Int,
) {
    if (position == null || owner == null) return
    LaunchedEffect(position, owner) {
        snapshotFlow { index() to offset() }
            .collect { (first, scrollOffset) -> position.write(owner, first, scrollOffset) }
    }
}
