package net.sigmabeta.sage.ui.tabshell

import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import net.sigmabeta.sage.ui.composables.ReExpandTopBarOnRouteChange
import net.sigmabeta.sage.ui.composables.TopBarScroll

/**
 * Brings the shell's top bar back whenever [contentKey] changes: for a screen that replaces its content, such as
 * two panes with one, while it stays the same screen. The new content starts at its top, and a bar that the old
 * content had scrolled away would leave it without a title and Back. After a navigation the shell does this
 * itself.
 *
 * Call it from the screen for as long as that is shown, not only beside some of its content, and give it a key
 * that changes only when the content is replaced. Content that keeps its scroll position should keep its bar.
 *
 * - The first [contentKey] does nothing: the shell has decided about the bar when the screen opened.
 * - A screen that is covered or on its way out does nothing.
 * - The shell runs the animation, at the app's animation scale. It ends with the bar fully shown, also when the key
 *   changes again or the screen is left meanwhile. Only a scroll by the user can take the bar away again.
 */
@Composable
fun ReExpandShellTopBarOnChange(contentKey: Any?) {
    val requests = LocalShellTopBarRequests.current
    val reporter = LocalShellRouteReporter.current
    val requestKey = LocalShellRequestKey.current
    val last = remember { LastContent(contentKey) }
    SideEffect {
        if (last.key != contentKey) {
            last.key = contentKey
            if (reporter.isShown(requestKey)) requests.reExpand()
        }
    }
}

/** Plain, unobserved memory of the content that was shown before. */
private class LastContent(var key: Any?)

/** Counts the times a screen asked for the top bar, for the shell to bring it back. */
@Stable
internal class ShellTopBarRequests {
    var count: Int by mutableIntStateOf(0)
        private set

    fun reExpand() {
        count++
    }
}

/** Provided by [SageTabShell] around every screen; there is no sensible default. */
internal val LocalShellTopBarRequests = staticCompositionLocalOf<ShellTopBarRequests> {
    error("No ShellTopBarRequests provided — call ReExpandShellTopBarOnChange from a screen inside SageTabShell.")
}

/**
 * Brings the bar held by [scroll] back on a route change and on each of [requests]. It is one animation for both,
 * in the shell, so that it goes on when the screen that asked is gone. A shared pane swap leaves the bar, or the
 * animation, as it is.
 */
@Composable
internal fun ReExpandShellTopBar(
    scroll: TopBarScroll,
    routeKey: Any?,
    isSharedPaneSwap: Boolean,
    requests: ShellTopBarRequests,
) {
    val count = requests.count
    val last = remember { LastContent(count) }
    ReExpandTopBarOnRouteChange(
        scroll = scroll,
        routeKey = routeKey to count,
        reExpand = !isSharedPaneSwap || last.key != count,
    )
    SideEffect { last.key = count }
}
