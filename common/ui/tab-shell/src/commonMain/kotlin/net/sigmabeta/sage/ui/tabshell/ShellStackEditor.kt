package net.sigmabeta.sage.ui.tabshell

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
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
    /**
     * [openInPlace] went back to [page], and the browser has not arrived there yet.
     *
     * @param open the stack's entry for the page, which is shown as it is, or null when it has none.
     * @param screen what was asked for last as that page: shown when the stack has no entry for it.
     * @param next another page that was asked for since.
     */
    private data class GoingBack(
        val page: ShellTarget,
        val open: Screen?,
        val screen: Screen,
        val next: Screen? = null,
    )

    private var goingBack: GoingBack? = null

    /** A page asked for while going back to another one. It opens in the place of that one, which is now shown. */
    var nextInPlace: Screen? by mutableStateOf(null)
        private set

    fun rearrange(tab: ShellTab, navigator: Navigator, stack: List<Screen>, open: Screen?) {
        val topBefore = navigator.lastItem
        catchUp(tab, topBefore)
        val root = navigator.items.first()
        val kept = navigator.items.associateBy { it.key }
        val items = (listOf(root) + stack.map { kept[it.key] ?: it }).distinctBy { it.key }
        val top = items.last()
        // A list that is a page again shows what it did before an item was beside it.
        items.dropLast(1).forEach { routeReports.dropSelection(tab.key, it) }
        if (open != null) routeReports.record(tab, top.key, open)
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
            history.keepShowing(route, top.key)
        }
    }

    /**
     * The browser arrived at [route]. Returns the screen to show for it, the stack's entry when that is open, or
     * null for the one the address names. Its own address can be another: a page is known by its screen key.
     */
    fun arriveAt(route: ShellTarget): Screen? {
        val arrived = goingBack?.takeIf { history.isPage(route, it.page) }
        goingBack = null
        nextInPlace = arrived?.next
        return arrived?.let { it.open ?: it.screen }
    }

    /** Something else was opened, so what [openInPlace] still waits for is not wanted any more. */
    fun forgetGoingBack() {
        goingBack = null
        nextInPlace = null
    }

    fun openInPlace(tab: ShellTab, navigator: Navigator, screen: Screen) {
        nextInPlace = null
        val back = goingBack
        when {
            back == null -> openNowInPlace(tab, navigator, screen)
            isPageOf(back, tab, screen) -> goingBack = back.copy(screen = screen, next = null)
            else -> goingBack = back.copy(next = screen)
        }
    }

    private fun isPageOf(back: GoingBack, tab: ShellTab, screen: Screen): Boolean =
        if (back.open == null) {
            history.isPage(back.page, shellRouteFor(tab, screen))
        } else {
            routeReports.isPage(tab.key, back.open, screen)
        }

    private fun openNowInPlace(tab: ShellTab, navigator: Navigator, screen: Screen) {
        val isPage = { entry: Screen -> routeReports.isPage(tab.key, entry, screen) }
        val top = navigator.lastItem
        if (isPage(top)) return
        catchUp(tab, top)
        // A page that is open may have reported another address since, and its entry has that one.
        val open = navigator.items.lastOrNull(isPage)
        val page = if (open == null) shellRouteFor(tab, screen) else routeReports.routeFor(tab, open)
        if (history.isBehind(page)) {
            // Set first: a host may arrive within the call, and that clears it.
            goingBack = GoingBack(page, open, screen)
            if (goBack()) return
            goingBack = null
        }
        if (open == null) navigator.replace(screen) else navigator.popUntil { it === open }
        val shown = navigator.lastItem
        history.report(routeReports.routeFor(tab, shown), push = false, shown.key)
        entryOwner.handOver(tab.keyFor(shown))
    }

    private fun catchUp(tab: ShellTab, top: Screen) =
        entryOwner.catchUp(tab.keyFor(top), routeReports.routeFor(tab, top))

    private fun ShellTab.keyFor(screen: Screen) = ShellRequestKey(key, screen.key)
}
