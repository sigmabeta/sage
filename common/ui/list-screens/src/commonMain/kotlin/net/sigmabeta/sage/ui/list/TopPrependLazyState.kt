package net.sigmabeta.sage.ui.list

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.staggeredgrid.LazyStaggeredGridState

/**
 * The slice of a lazy-scroll state that [KeepTopOnPrepend] needs, so one effect drives
 * [LazyListState], [LazyGridState] and [LazyStaggeredGridState].
 */
internal interface TopPrependLazyState {
    /** True when the first item sits at the very start of the viewport (index 0, offset 0). */
    val isScrolledToTop: Boolean

    /** Puts index 0 at the start of the viewport on the next measure, dropping the key anchor. */
    fun requestScrollToTop()
}

internal fun LazyListState.asTopPrependState(): TopPrependLazyState = object : TopPrependLazyState {
    override val isScrolledToTop
        get() = firstVisibleItemIndex == 0 && firstVisibleItemScrollOffset == 0

    override fun requestScrollToTop() = requestScrollToItem(0, 0)
}

internal fun LazyGridState.asTopPrependState(): TopPrependLazyState = object : TopPrependLazyState {
    override val isScrolledToTop
        get() = firstVisibleItemIndex == 0 && firstVisibleItemScrollOffset == 0

    override fun requestScrollToTop() = requestScrollToItem(0, 0)
}

internal fun LazyStaggeredGridState.asTopPrependState(): TopPrependLazyState = object : TopPrependLazyState {
    override val isScrolledToTop
        get() = firstVisibleItemIndex == 0 && firstVisibleItemScrollOffset == 0

    override fun requestScrollToTop() = requestScrollToItem(0, 0)
}
