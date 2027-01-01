package net.sigmabeta.sage.ui.tabshell

import cafe.adriel.voyager.core.screen.Screen
import net.sigmabeta.sage.webshell.BrowserNavigation

/**
 * The browser's entries as the shell wants them: decides which reported routes are entries of their own, and
 * puts a list's entry behind its item. Without a browser it does nothing.
 *
 * In a wide window an item beside its list is no page of its own (see [ShellItemScreen]), so moving between the
 * list and its items rewrites the entry. In a narrow one each is a page.
 *
 * @param rootKeyOf the screen key of a tab's root, which a [ShellTarget] leaves out.
 */
internal class ShellHistory(
    private val rootKeyOf: (tabKey: String) -> String?,
    private val isWide: () -> Boolean,
) {
    private var browser: BrowserNavigation<ShellTarget>? = null

    /** The route last reported, or the one the browser moved to since. */
    private var shown: ShellTarget? = null

    /** The key of the stack entry that shows [shown], which may have reported it, or null while that is unknown. */
    private var shownBy: String? = null

    /** The depths of the entries that were current in a wide window and not turned into a list's since. */
    private val shownWide = mutableSetOf<Int>()

    /** Starts over with [browserNavigation], which is about to apply the address the page was loaded with. */
    fun attach(browserNavigation: BrowserNavigation<ShellTarget>) {
        browser = browserNavigation
        shown = null
        shownBy = null
        shownWide.clear()
    }

    /** The browser moved to the entry of [target]. */
    fun onAddress(target: ShellTarget) {
        shown = target
        shownBy = null
        markIfWide()
    }

    /** The stack has followed the browser: its entry [screenKey] shows the address. */
    fun onAddressShown(screenKey: String) {
        shownBy = screenKey
    }

    /** The window has become wide with the current entry on display. */
    fun onWide() = markIfWide()

    /**
     * The shell shows [route]: in a new entry with [push], unless it is on the same page as the last one.
     *
     * [screenKey] is the stack entry that shows it, when that isn't the route's own screen: a list that reported
     * its filter is still the page its items are beside.
     */
    fun report(route: ShellTarget, push: Boolean, screenKey: String? = null) {
        val isSamePage = isWide() && sharePage(route, screenKey)
        shown = route
        shownBy = screenKey
        write(route, push && !isSamePage)
    }

    /** The shell still shows what it did, as [route]: the current entry gets that address if it has another. */
    fun keepShowing(route: ShellTarget, screenKey: String? = null) {
        if (shown != route) report(route, push = false, screenKey) else shownBy = screenKey
    }

    /**
     * [item] is a page now, over the page of its [list]. Its entry gets the list's behind it, unless that is
     * there, if the item [wasBeside] the list until now or its entry was last shown in a wide window.
     */
    fun showItemPage(item: ShellTarget, list: ShellTarget, wasBeside: Boolean) {
        val depth = browser?.depth ?: return
        when {
            isPage(shown, list) -> report(item, push = true)

            !isBehind(list) && (wasBeside || depth in shownWide) -> {
                shownWide -= depth
                report(list, push = false)
                report(item, push = true)
            }

            else -> keepShowing(item)
        }
    }

    /** Whether the entry behind the current one is known to be [page]'s. */
    fun isBehind(page: ShellTarget): Boolean = isPage(browser?.behind, page)

    private fun write(route: ShellTarget, push: Boolean) {
        val browser = browser ?: return
        val depth = browser.depth
        browser.onRouteChanged(route, push)
        // A new entry drops those ahead, and must not be taken for one of them.
        if (browser.depth > depth) shownWide.removeAll { it > depth }
        markIfWide()
    }

    private fun markIfWide() {
        val depth = browser?.depth
        if (depth != null && isWide()) shownWide += depth
    }

    /** Whether a wide window has [shown] and [route] on one page because of an item beside its list. */
    private fun sharePage(route: ShellTarget, screenKey: String?): Boolean {
        val last = shown
        return last != null && last.tabKey == route.tabKey &&
            (last.screen.isBesideList || route.screen.isBesideList) &&
            last.widePageKey(shownBy) == route.widePageKey(screenKey)
    }

    /** Whether [one] and [other] name the same page: the tab and the screen key are the same. */
    fun isPage(one: ShellTarget?, other: ShellTarget): Boolean =
        one != null && one.tabKey == other.tabKey && one.keyOf(one.screen) == other.keyOf(other.screen)

    private fun ShellTarget.widePageKey(screenKey: String?): String? =
        if (screen.isBesideList) screen.outermostListKey(rootKeyOf(tabKey)) else screenKey ?: keyOf(screen)

    private fun ShellTarget.keyOf(screen: Screen?): String? = screen?.key ?: rootKeyOf(tabKey)
}

/** Whether a wide window shows this beside its list instead of as a page. */
internal val Screen?.isBesideList: Boolean get() = this is ShellItemScreen && !isPageWhenWide

/**
 * The keys of the lists this is beside in a wide window, nearest first: its own, that one's own when it is an
 * item beside a list itself, and so on. Empty when it isn't [isBesideList]. Items that name each other end it.
 */
internal fun Screen?.listKeys(rootKey: String?): Set<String?> = buildSet {
    var screen = this@listKeys
    while (screen.isBesideList) {
        screen = (screen as ShellItemScreen).listScreen
        if (!add(screen?.key ?: rootKey)) break
    }
}

/** The key of the page a wide window shows this item on: the first list that isn't beside another. */
private fun Screen?.outermostListKey(rootKey: String?): String? {
    var screen = this
    repeat(listKeys(rootKey).size) { screen = (screen as ShellItemScreen).listScreen }
    // Items that name each other have no such list. Any key will do that is the same for all of them.
    return if (screen.isBesideList) listKeys(rootKey).filterNotNull().minOrNull() else screen?.key ?: rootKey
}
