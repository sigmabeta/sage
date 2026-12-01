package net.sigmabeta.sage.list

import net.sigmabeta.sage.appcomm.LCE

/**
 * The contiguous part of a paged source that a screen has loaded, plus what it is loading now.
 *
 * Immutable, and meant to be held by a [ListState] as one field. A [PagedWindowController] produces
 * every later value; [toListItems] renders one.
 *
 * Rows are distinct by the controller's id selector. Because duplicates are dropped, `start + index`
 * is a row's position in the source only while the source returns no duplicates, and [end] can be
 * larger than `start` plus the number of rows.
 */
data class PagedWindow<out T>(
    /** The rows, or the state of the first page while there are none. */
    val content: LCE<List<T>> = LCE.Uninitialized,
    /** Offset of the window's first row in the source. */
    val start: Int = 0,
    /** Offset just past the last row fetched; where the next page starts. */
    val end: Int = start,
    /** Whether earlier rows may exist above the window. */
    val hasMoreBefore: Boolean = start > 0,
    /** Whether later rows may exist below the window. */
    val hasMoreAfter: Boolean = true,
    /** Whether the page above is in flight. */
    val loadingPrevious: Boolean = false,
    /** Whether the page below is in flight. */
    val loadingMore: Boolean = false,
)
