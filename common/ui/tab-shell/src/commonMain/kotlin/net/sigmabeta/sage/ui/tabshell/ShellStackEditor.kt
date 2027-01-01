package net.sigmabeta.sage.ui.tabshell

import cafe.adriel.voyager.core.screen.Screen
import cafe.adriel.voyager.navigator.Navigator

/**
 * Changes a tab's stack together with the history entry, in one step: no screen can report a route in between.
 * For [ShellNavigator.rearrange] and [ShellNavigator.openInPlace], on the stack of the active tab.
 */
internal class ShellStackEditor(
    private val routeReports: ShellRouteReports,
    private val history: ShellHistory,
    private val entryOwner: ShellEntryOwner,
    private val isWide: () -> Boolean,
    /** Asks the browser to go back; false when it doesn't. */
    private val goBack: () -> Boolean,
) {
    fun rearrange(tab: ShellTab, navigator: Navigator, stack: List<Screen>, open: Screen?) {
        val topBefore = navigator.lastItem
        catchUp(tab, topBefore)
        val root = navigator.items.first()
        val kept = navigator.items.associateBy { it.key }
        val items = (listOf(root) + stack.map { kept[it.key] ?: it }).distinctBy { it.key }
        val top = items.last()
        // A list that is a page again shows itself, not the item that was beside it.
        items.dropLast(1)
            .filter { routeReports.routeFor(tab, it).screen.let { shown -> shown !== it && shown.isBesideList } }
            .forEach { routeReports.record(tab.keyFor(it), it) }
        if (open != null) routeReports.record(tab.keyFor(top), open)
        writeEntry(tab, topBefore, below = items.getOrNull(items.lastIndex - 1), top)
        if (navigator.items.map { it.key } != items.map { it.key }) navigator.replaceAll(items)
        if (top.key != topBefore.key) entryOwner.handOver(tab.keyFor(top))
    }

    private fun writeEntry(tab: ShellTab, topBefore: Screen, below: Screen?, top: Screen) {
        val route = routeReports.routeFor(tab, top)
        val item = route.screen as? ShellItemScreen
        val listKey = item?.listScreen?.key ?: tab.root.key
        if (item != null && below?.key == listKey && !isWide()) {
            val list = routeReports.routeFor(tab, below)
            history.showItemPage(route, list, wasBeside = topBefore.key == listKey)
        } else {
            history.keepShowing(route)
        }
    }

    fun openInPlace(tab: ShellTab, navigator: Navigator, screen: Screen) {
        val isPage = { entry: Screen -> routeReports.isPage(tab.key, entry, screen) }
        val top = navigator.lastItem
        if (isPage(top)) return
        catchUp(tab, top)
        // A page that is open may have reported another address since, and its entry has that one.
        val open = navigator.items.lastOrNull(isPage)
        val page = if (open == null) shellRouteFor(tab, screen) else routeReports.routeFor(tab, open)
        if (history.isBehind(page) && goBack()) return
        if (open == null) navigator.replace(screen) else navigator.popUntil { it === open }
        val shown = navigator.lastItem
        history.report(routeReports.routeFor(tab, shown), push = false)
        entryOwner.handOver(tab.keyFor(shown))
    }

    private fun catchUp(tab: ShellTab, top: Screen) =
        entryOwner.catchUp(tab.keyFor(top), routeReports.routeFor(tab, top))

    private fun ShellTab.keyFor(screen: Screen) = ShellRequestKey(key, screen.key)
}
