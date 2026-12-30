package net.sigmabeta.sage.ui.composables

import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember

/**
 * Keeps a lazy list, grid or row that is scrolled exactly to its start at the start when items
 * are prepended, so the new items show and the existing ones move along. Lazy layouts otherwise
 * anchor the old first item by key, which would push the new items past the start edge. A list
 * that is scrolled at all keeps that key anchoring, so its visible content stays in place. A
 * reorder that moves the old first key further along is treated like a prepend, keeping a
 * start-scrolled list at its start.
 *
 * Use it only on non-paginated screens: `PaginationEffects` deliberately pins the first visible
 * row when a previous page lands, and the two must not compete.
 *
 * Pass [keys] remembered from the item list, so an unchanged list costs nothing on recomposition.
 *
 * The check runs in a [SideEffect]: it is applied after the composition that carries the new
 * items and before their first measure, so the scroll position it reads is still the one the
 * user saw, and the reads are not observed, so scrolling never recomposes the screen.
 */
@Composable
fun KeepStartOnPrepend(scrollState: PrependLazyState, keys: List<Any>) {
    val tracker = remember(scrollState) { KeyTracker() }
    SideEffect {
        val previous = tracker.keys
        tracker.keys = keys
        if (previous !== keys && isPrepend(previous, keys) && scrollState.isAtStart) {
            scrollState.requestScrollToStart()
        }
    }
}

/**
 * True when [previous] was non-empty and its first key now sits after the start of [current].
 * A reorder that moves the old first key further along also counts, keeping a start-scrolled
 * list at its start.
 */
fun isPrepend(previous: List<Any>, current: List<Any>): Boolean {
    val firstKey = previous.firstOrNull() ?: return false
    return current.indexOf(firstKey) > 0
}

/** Plain, unobserved memory of the last keys the effect saw. */
private class KeyTracker {
    var keys: List<Any> = emptyList()
}
