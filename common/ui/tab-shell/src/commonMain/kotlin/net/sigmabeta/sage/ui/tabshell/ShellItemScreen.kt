package net.sigmabeta.sage.ui.tabshell

import cafe.adriel.voyager.core.screen.Screen

/**
 * An item of a list, with an address of its own.
 *
 * In a narrow window it is a page over its list, with its own history entry. At
 * [net.sigmabeta.sage.list.WidthClass.EXPANDED] it is shown beside the list, and the two are one page with one
 * history entry: moving between them, or to another item of the list, rewrites the entry.
 *
 * The app keeps which item is chosen and gives the stack its shape with [ShellNavigator.rearrange]. A list and
 * its items usually share a [SharedListPaneScreen.listPaneKey] too, so that they swap without a slide.
 */
interface ShellItemScreen : Screen {
    /**
     * The page of the list this is an item of, or null when that is the tab's root. It may be an item itself: if
     * that one is beside its own list in a wide window, all three are one page there.
     */
    val listScreen: Screen?

    /** Whether it stays a page of its own in a wide window, with its own history entry. */
    val isPageWhenWide: Boolean get() = false
}
