package net.sigmabeta.sage.ui.list

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.LazyGridState

/**
 * The slice of a lazy-scroll state that [StayAtBottom] needs, so one effect drives
 * [LazyListState] and [LazyGridState]. Only non-paginated list and regular-grid screens use it;
 * paginated screens, staggered grids and `ReorderableScreen` ignore `staysAtBottom`.
 */
internal interface StayAtBottomLazyState {
    /**
     * True when the viewport is scrolled off the top and cannot scroll any further down. Content
     * that fits the viewport is at the top, not at the bottom.
     */
    val isAtBottom: Boolean

    /**
     * Brings the end of the content, less its bottom padding, to the bottom of the viewport on
     * the next measure. The end of the content is not always the end of [lastIndex]: in a grid a
     * taller cell in the same row can end lower.
     */
    fun requestScrollToBottom(lastIndex: Int)
}

/**
 * Offset into the last item requested to reach the bottom. The last row can be taller than the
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
