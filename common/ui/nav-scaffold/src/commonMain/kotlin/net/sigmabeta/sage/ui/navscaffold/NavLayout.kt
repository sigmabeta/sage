package net.sigmabeta.sage.ui.navscaffold

import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import net.sigmabeta.sage.list.WidthClass

/** The navigation chrome the window's width class and chrome flags select. */
internal enum class NavLayout { None, BottomBar, Rail }

internal fun navLayoutFor(widthClass: WidthClass, showNavBar: Boolean): NavLayout = when {
    !showNavBar -> NavLayout.None
    widthClass == WidthClass.COMPACT -> NavLayout.BottomBar
    else -> NavLayout.Rail
}

internal fun navItemsFor(layout: NavLayout, items: List<ShellNavItem>): List<ShellNavItem> =
    when (layout) {
        NavLayout.None -> emptyList()
        NavLayout.Rail -> items
        NavLayout.BottomBar -> items.filter { it.placement == ShellNavPlacement.Both }
    }

internal fun isNavItemSelected(item: ShellNavItem, selectedKey: String?, layout: NavLayout): Boolean =
    item.key == selectedKey &&
        (layout != NavLayout.BottomBar || item.placement == ShellNavPlacement.Both)

/** The edges the rail pads itself past: its start edge and full height, never the end or the IME. */
internal val railInsetSides: WindowInsetsSides =
    WindowInsetsSides.Start + WindowInsetsSides.Vertical

/** The column consumes the start inset when the rail already covers it; otherwise nothing. */
internal fun columnConsumedInsetSides(railVisible: Boolean): WindowInsetsSides? =
    if (railVisible) WindowInsetsSides.Start else null

/** List content clears both sides, or only the end edge beside a rail that covers the start. */
internal fun listSideInsetSides(railVisible: Boolean): WindowInsetsSides =
    if (railVisible) WindowInsetsSides.End else WindowInsetsSides.Horizontal

/** The snackbar keeps clear of horizontal cutouts, and of the bottom edge when no bar covers it. */
internal fun snackbarInsetSides(bottomBarVisible: Boolean): WindowInsetsSides =
    if (bottomBarVisible) {
        WindowInsetsSides.Horizontal
    } else {
        WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom
    }

/** The bottom bar already covers the navigation bar; content consumes it only while the bar shows. */
internal fun contentConsumedInsetSides(bottomBarVisible: Boolean): WindowInsetsSides? =
    if (bottomBarVisible) WindowInsetsSides.Bottom else null

/** The edges the bottom overlay pads itself past: horizontal cutouts and the bottom edge. */
internal val bottomOverlayInsetSides: WindowInsetsSides =
    WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom

/**
 * The height lists reserve for the bottom overlay: [measuredHeight] while the overlay exists and
 * [showOverlay] is true, otherwise zero. Never includes the system navigation bar or the IME.
 */
internal fun reservedBottomOverlayHeight(
    measuredHeight: Dp?,
    showOverlay: Boolean,
    hasOverlay: Boolean,
): Dp = if (hasOverlay && showOverlay) measuredHeight ?: 0.dp else 0.dp

/** Whether the top bar's collapse follows content scrolling on a window [windowHeight] tall. */
internal fun shouldAttachTopBarNestedScroll(collapse: TopBarCollapse, windowHeight: Dp): Boolean =
    when (collapse) {
        TopBarCollapse.Always -> true
        is TopBarCollapse.ShortWindowsOnly -> windowHeight < collapse.maxHeight
    }
