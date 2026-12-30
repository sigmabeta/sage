package net.sigmabeta.sage.ui.composables

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.staggeredgrid.LazyStaggeredGridState

/**
 * The slice of a lazy-scroll state that [KeepStartOnPrepend] needs, so one effect drives
 * [LazyListState], [LazyGridState] and [LazyStaggeredGridState] along either axis.
 */
interface PrependLazyState {
    /** True when the first item sits at the very start of the viewport (index 0, offset 0). */
    val isAtStart: Boolean

    /** Puts index 0 at the start of the viewport on the next measure, dropping the key anchor. */
    fun requestScrollToStart()
}

/** Adapts a [LazyListState] for [KeepStartOnPrepend], along whichever axis it scrolls. */
fun LazyListState.asPrependState(): PrependLazyState = object : PrependLazyState {
    override val isAtStart
        get() = firstVisibleItemIndex == 0 && firstVisibleItemScrollOffset == 0

    override fun requestScrollToStart() = requestScrollToItem(0, 0)
}

/** Adapts a [LazyGridState] for [KeepStartOnPrepend], along whichever axis it scrolls. */
fun LazyGridState.asPrependState(): PrependLazyState = object : PrependLazyState {
    override val isAtStart
        get() = firstVisibleItemIndex == 0 && firstVisibleItemScrollOffset == 0

    override fun requestScrollToStart() = requestScrollToItem(0, 0)
}

/** Adapts a [LazyStaggeredGridState] for [KeepStartOnPrepend], along whichever axis it scrolls. */
fun LazyStaggeredGridState.asPrependState(): PrependLazyState = object : PrependLazyState {
    override val isAtStart
        get() = firstVisibleItemIndex == 0 && firstVisibleItemScrollOffset == 0

    override fun requestScrollToStart() = requestScrollToItem(0, 0)
}
