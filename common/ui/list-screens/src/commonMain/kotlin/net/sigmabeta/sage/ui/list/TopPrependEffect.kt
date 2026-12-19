package net.sigmabeta.sage.ui.list

import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember

/**
 * Keeps a lazy list or grid that is scrolled exactly to the top at the top when items are
 * prepended, so the new items show and the existing ones move down. Lazy layouts otherwise anchor
 * the old first item by key, which would push the new items above the viewport. A screen that is
 * scrolled at all keeps that key anchoring, so its visible content stays in place. A reorder that
 * moves the old first key down is treated like a prepend, keeping a top-scrolled screen at the top.
 *
 * Use it only on non-paginated screens: [PaginationEffects] deliberately pins the first visible
 * row when a previous page lands, and the two must not compete.
 *
 * The check runs in a [SideEffect]: it is applied after the composition that carries the new
 * items and before their first measure, so the scroll position it reads is still the one the
 * user saw, and the reads are not observed, so scrolling never recomposes the screen.
 */
@Composable
internal fun KeepTopOnPrepend(scrollState: TopPrependLazyState, keys: List<Any>) {
    val tracker = remember(scrollState) { KeyTracker() }
    SideEffect {
        val previous = tracker.keys
        tracker.keys = keys
        if (previous !== keys && isPrepend(previous, keys) && scrollState.isScrolledToTop) {
            scrollState.requestScrollToTop()
        }
    }
}

/**
 * True when [previous] was non-empty and its first key now sits below the start of [current].
 * A reorder that moves the old first key down also counts, keeping a top-scrolled screen at the top.
 */
internal fun isPrepend(previous: List<Any>, current: List<Any>): Boolean {
    val firstKey = previous.firstOrNull() ?: return false
    return current.indexOf(firstKey) > 0
}

/** Plain, unobserved memory of the last keys the effect saw. */
private class KeyTracker {
    var keys: List<Any> = emptyList()
}
