package net.sigmabeta.sage.ui.list

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.staggeredgrid.LazyStaggeredGridState

/**
 * The slice of a lazy-scroll state that [StayAtBottom] needs, so one effect drives
 * [LazyListState], [LazyGridState] and [LazyStaggeredGridState].
 */
internal interface StayAtBottomLazyState {
    /**
     * True when the viewport is scrolled off the top and cannot scroll any further down. Content
     * that fits the viewport is at the top, not at the bottom.
     */
    val isAtBottom: Boolean

    /** Puts [lastIndex] at the bottom of the viewport on the next measure. */
    fun requestScrollToBottom(lastIndex: Int)
}

/**
 * Offset into the last item requested to reach the bottom. A last row can be taller than the
 * viewport, so the offset has to be at least as tall as any row; the lazy layouts clamp an
 * overscroll to the end of their content, including bottom content padding. One million pixels is
 * far taller than any realistic row and leaves enough headroom below `Int.MAX_VALUE` that layout
 * arithmetic adding item sizes cannot overflow.
 */
private const val BOTTOM_SCROLL_OFFSET = 1_000_000

internal fun LazyListState.asStayAtBottomState(): StayAtBottomLazyState = object : StayAtBottomLazyState {
    override val isAtBottom
        get() = !canScrollForward && canScrollBackward

    override fun requestScrollToBottom(lastIndex: Int) =
        requestScrollToItem(lastIndex, BOTTOM_SCROLL_OFFSET)
}

internal fun LazyGridState.asStayAtBottomState(): StayAtBottomLazyState = object : StayAtBottomLazyState {
    override val isAtBottom
        get() = !canScrollForward && canScrollBackward

    override fun requestScrollToBottom(lastIndex: Int) =
        requestScrollToItem(lastIndex, BOTTOM_SCROLL_OFFSET)
}

internal fun LazyStaggeredGridState.asStayAtBottomState(): StayAtBottomLazyState =
    object : StayAtBottomLazyState {
        override val isAtBottom
            get() = !canScrollForward && canScrollBackward

        override fun requestScrollToBottom(lastIndex: Int) =
            requestScrollToItem(lastIndex, BOTTOM_SCROLL_OFFSET)
    }
