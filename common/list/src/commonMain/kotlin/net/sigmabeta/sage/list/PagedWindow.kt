package net.sigmabeta.sage.list

import net.sigmabeta.sage.appcomm.LCE

data class PagedWindow<out T>(
    val content: LCE<List<T>> = LCE.Uninitialized,
    val start: Int = 0,
    val end: Int = start,
    val hasMoreBefore: Boolean = start > 0,
    val hasMoreAfter: Boolean = true,
    val loadingPrevious: Boolean = false,
    val loadingMore: Boolean = false,
)
