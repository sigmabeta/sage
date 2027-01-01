package net.sigmabeta.sage.ui.navscaffold

import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import net.sigmabeta.sage.list.WidthClass

/** The navigation bar a window of a width class has, while its chrome shows one. */
internal enum class NavLayout { BottomBar, Rail }

internal fun navLayoutFor(widthClass: WidthClass): NavLayout =
    if (widthClass == WidthClass.COMPACT) NavLayout.BottomBar else NavLayout.Rail

internal fun navItemsFor(layout: NavLayout, items: List<ShellNavItem>): List<ShellNavItem> =
    when (layout) {
        NavLayout.Rail -> items
        NavLayout.BottomBar -> items.filter { it.placement == ShellNavPlacement.Both }
    }

internal fun isNavItemSelected(item: ShellNavItem, selectedKey: String?, layout: NavLayout): Boolean =
    item.key == selectedKey &&
        (layout != NavLayout.BottomBar || item.placement == ShellNavPlacement.Both)

/** The edges the rail pads itself past: its start edge and full height, never the end or the IME. */
internal val railInsetSides: WindowInsetsSides =
    WindowInsetsSides.Start + WindowInsetsSides.Vertical

/** The edges the bottom bar pads itself past. */
internal val bottomBarInsetSides: WindowInsetsSides =
    WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom

/** The edges the bottom overlay and the snackbars pad themselves past: horizontal cutouts and the bottom edge. */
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
