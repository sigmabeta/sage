package net.sigmabeta.sage.ui.list

import androidx.compose.runtime.Composable
import androidx.compose.runtime.NonRestartableComposable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember

/**
 * Keeps a lazy list or grid that is scrolled exactly to the bottom at the bottom when its items
 * change, so rows appended below the viewport come into view and the bottom edge stays put. A
 * screen scrolled anywhere else keeps the lazy layout's key anchoring, so its visible rows stay
 * where they are. A row that grows in place counts as a change too, and keeps its bottom edge
 * visible even when it is taller than the viewport.
 *
 * The check runs in a [SideEffect]: it is applied after the composition that carries the new
 * items and before their first measure, so the scroll position it reads is the one the user saw,
 * and the reads are not observed, so scrolling never recomposes the screen.
 *
 * Only use it on non-paginated screens, and only when the screen's state opts in through
 * `ListState.staysAtBottom`: [PaginationEffects] deliberately pins the first visible row when a
 * previous page lands, and the two must not compete. [KeepTopOnPrepend] uses the same keys and
 * position; the two cannot both fire, because being at the bottom requires being scrolled off
 * the top.
 *
 * It is [NonRestartableComposable] so a parent recomposition that keeps the same key values still
 * reaches the effect: Compose would otherwise skip the call because the new key list equals the
 * old one, and a row that grows in place would never be followed.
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
 * True when [previous] and [current] have at least one key in common. A wholesale replacement
 * shares no key and is left alone, so a screen that swaps its whole content does not jump.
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
