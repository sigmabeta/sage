package net.sigmabeta.sage.ui.tabshell

import androidx.compose.runtime.Composable
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.painter.Painter
import cafe.adriel.voyager.core.screen.Screen
import cafe.adriel.voyager.navigator.tab.Tab
import cafe.adriel.voyager.navigator.tab.TabOptions
import net.sigmabeta.sage.ui.navscaffold.ShellNavItem

/**
 * A top-level destination in [SageTabShell], as a Voyager [Tab].
 *
 * [navItem] supplies the rail or bottom-bar entry (including its placement), and its
 * [ShellNavItem.key] is the tab's [key]: the key the nav chrome selects, [ShellTarget.tabKey] and
 * the Voyager screen key for the tab, so it must be stable. [root] is the long-lived screen at the
 * bottom of the tab's own stack, so its screen key is stable too. [Content] hosts the tab's inner
 * `Navigator`.
 */
abstract class ShellTab(
    val navItem: ShellNavItem,
    val root: Screen,
) : Tab {
    override val key: String
        get() = navItem.key

    override val options: TabOptions
        @Composable get() = TabOptions(
            // The shell's nav chrome comes from navItem; Tab.options only satisfies Voyager's Tab.
            index = 0u,
            title = navItem.label,
            icon = EmptyTabIcon,
        )

    @Composable
    override fun Content() {
        ShellTabContent(this)
    }
}

/**
 * Marker for a screen pushed onto the active tab's stack that belongs to no tab. While it is on
 * top, the shell selects no nav item.
 */
interface TablessScreen

private object EmptyTabIcon : Painter() {
    override val intrinsicSize: Size get() = Size.Zero

    override fun DrawScope.onDraw() = Unit
}
