package net.sigmabeta.sage.ui.list

import androidx.compose.runtime.Composable
import androidx.compose.runtime.NonRestartableComposable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember

/**
 * Keeps a lazy list or regular grid that is scrolled exactly to the bottom at the bottom when its
 * items change, so rows appended below the viewport come into view and the end of the content
 * stays put. A screen scrolled anywhere else keeps the lazy layout's key anchoring, so its
 * visible rows stay where they are. A row that grows in place counts as a change too, and keeps
 * its bottom visible even when it is taller than the viewport. A replacement is ignored only
 * when no key survives; a screen that keeps, for example, a header row still follows.
 *
 * The check runs in a [SideEffect]: it is applied after the composition that carries the new
 * items and before their first measure, so the scroll position it reads is the one the user saw,
 * and the reads are not observed, so scrolling never recomposes the screen.
 *
 * Only use it on non-paginated list and regular-grid screens, and only when the screen's state
 * opts in through `ListState.staysAtBottom`. [PaginationEffects] deliberately pins the first
 * visible row when a previous page lands, and the two must not compete. Staggered grids and
 * `ReorderableScreen` ignore the flag too: going to the end of a staggered grid can move visible
 * items to another column. [net.sigmabeta.sage.ui.composables.KeepStartOnPrepend] uses the same
 * keys and position; the two cannot both fire, because being at the bottom requires being
 * scrolled off the top.
 *
 * It is [NonRestartableComposable] because Compose otherwise skips the call when the new key list
 * equals the old one by `==` (the same key values, as when a row grows in place), so the
 * [SideEffect] would never see the change even though `remember(items)` recomputed the keys.
 */
@Composable
@NonRestartableComposable
internal fun StayAtBottom(scrollState: StayAtBottomLazyState, keys: List<Any>) {
    val tracker = remember(scrollState) { BottomKeyTracker() }
    SideEffect {
        val previous = tracker.keys
        tracker.keys = keys
        if (previous !== keys && retainsAnyKey(previous, keys) && scrollState.isAtBottom) {
            scrollState.requestScrollToBottom(keys.lastIndex)
        }
    }
}

/**
 * True when [previous] and [current] have at least one key in common. A replacement is ignored
 * only when no key survives; a screen that keeps, for example, a header row still follows.
 */
internal fun retainsAnyKey(previous: List<Any>, current: List<Any>): Boolean {
    if (previous.isEmpty() || current.isEmpty()) return false
    val currentKeys = current.toHashSet()
    return previous.any { it in currentKeys }
}

/** Plain, unobserved memory of the last keys the effect saw. */
private class BottomKeyTracker {
    var keys: List<Any> = emptyList()
}
