package net.sigmabeta.sage.ui.tabshell

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.staticCompositionLocalOf
import cafe.adriel.voyager.core.screen.Screen

/**
 * Reports that the screen calling this now shows what [screen] would show: the same destination with
 * another argument, such as a list with a filter chosen or a viewer swiped to its next item.
 *
 * Nothing is pushed. The screen on the stack stays, with its key, state and view models;
 * [ShellNavigator.route] gives [screen] instead, and on the web the current history entry is rewritten to
 * its address, so one Back still leaves. Browser Back or Forward to that address returns to the screen that
 * reported it.
 *
 * - [screen] needs value equality, and must equal what the app's codec decodes from its address.
 * - Pass the calling screen itself (or the tab's root) once it shows its original content again.
 * - Only the active top screen's report counts. One from a covered or outgoing screen is ignored, and made
 *   again when the screen is back on top.
 * - The last report lasts as long as the screen is on its tab's stack, and is saved with it.
 */
@Composable
fun ReportShellRoute(screen: Screen) {
    val reporter = LocalShellRouteReporter.current
    val requestKey = LocalShellRequestKey.current
    val isShown = reporter.isShown(requestKey)
    LaunchedEffect(reporter, requestKey, screen, isShown) {
        if (isShown) reporter.reportRoute(requestKey, screen)
    }
}

/** The shell's side of [ReportShellRoute]. */
internal interface ShellRouteReporter {
    /** Whether the screen filed under [requestKey] is the active top screen, with no navigation waiting. */
    fun isShown(requestKey: ShellRequestKey): Boolean

    /** Takes [screen] as what the screen filed under [requestKey] shows, if that screen [isShown]. */
    fun reportRoute(requestKey: ShellRequestKey, screen: Screen)
}

/** Provided by [SageTabShell] around every screen; there is no sensible default. */
internal val LocalShellRouteReporter = staticCompositionLocalOf<ShellRouteReporter> {
    error("No ShellRouteReporter provided — call ReportShellRoute from a screen inside SageTabShell.")
}

/** Provided by [SageTabShell] around the tabs; there is no sensible default. */
internal val LocalShellRouteReports = staticCompositionLocalOf<ShellRouteReports> {
    error("No ShellRouteReports provided — render tabs inside SageTabShell.")
}

/**
 * What a screen shows: [screen], and [own], which it last reported when no item was beside it. They differ while a
 * list reports the item chosen in it. [own] is null when it never reported anything else.
 */
private data class RouteReport(val screen: Screen, val own: Screen?)

/** What each screen on a stack last reported through [ReportShellRoute], by the tab and screen it came from. */
@Stable
internal class ShellRouteReports private constructor(restored: Map<ShellRequestKey, RouteReport>) {
    constructor() : this(emptyMap())

    private val reports = mutableStateMapOf<ShellRequestKey, RouteReport>().apply { putAll(restored) }

    /** The entry [entryKey] on [tab]'s stack shows [screen]: an item beside it, or something of its own. */
    fun record(tab: ShellTab, entryKey: String, screen: Screen) {
        val key = ShellRequestKey(tab.key, entryKey)
        val isSelection = entryKey in screen.listKeys(tab.root.key)
        reports[key] = RouteReport(screen, own = if (isSelection) reports[key]?.own else screen)
    }

    /** [entry], on [tabKey]'s stack, has no item beside it any more: it shows its own last report, or itself. */
    fun dropSelection(tabKey: String, entry: Screen) {
        val key = ShellRequestKey(tabKey, entry.key)
        val report = reports[key] ?: return
        val own = report.own ?: entry
        if (report.screen != own) reports[key] = RouteReport(own, own)
    }

    /** Whether [entry], on [tabKey]'s stack, has reported. */
    fun hasReport(tabKey: String, entry: Screen): Boolean = ShellRequestKey(tabKey, entry.key) in reports

    /** Whether [entry], on [tabKey]'s stack, is the page [screen]: by its key, or as what it reported. */
    fun isPage(tabKey: String, entry: Screen, screen: Screen): Boolean =
        entry.key == screen.key || reports[ShellRequestKey(tabKey, entry.key)]?.screen == screen

    /** The route [entry] on [tab]'s stack has now: what it reported, else itself. */
    fun routeFor(tab: ShellTab, entry: Screen): ShellTarget =
        shellRouteFor(tab, reports[ShellRequestKey(tab.key, entry.key)]?.screen ?: entry)

    /**
     * The entry of [tab]'s [stack] (root first) to return to for [target], or null when there is none.
     *
     * The topmost entry whose route is [target] now, else the topmost that was opened as [target] and has
     * reported another route since. With [leaveTop] an entry below the top one is preferred: a screen may
     * report the address of one below it, and going back between their two history entries must leave it.
     */
    fun entryFor(tab: ShellTab, stack: List<Screen>, target: Screen?, leaveTop: Boolean): Screen? {
        val topFirst = stack.asReversed()
        val candidates =
            if (leaveTop && hasReport(tab.key, topFirst.first())) topFirst.drop(1) + topFirst.first() else topFirst
        return candidates.firstOrNull { routeFor(tab, it).screen == target }
            ?: candidates.firstOrNull { it == (target ?: stack.first()) }
    }

    /** Forgets [tabKey]'s screens that are not among [screenKeys], its stack. */
    fun retainStack(tabKey: String, screenKeys: Set<String>) {
        reports.keys.filter { it.tabKey == tabKey && it.screenKey !in screenKeys }.forEach(reports::remove)
    }

    companion object {
        /** Saves the reported screens as Voyager saves the stack's: as they are. */
        val Saver: Saver<ShellRouteReports, *> = listSaver<ShellRouteReports, Any?>(
            save = { saved ->
                saved.reports.flatMap { (key, report) -> listOf(key.tabKey, key.screenKey, report.screen, report.own) }
            },
            restore = { values ->
                ShellRouteReports(
                    values.chunked(SAVED_PARTS).associate { (tabKey, screenKey, screen, own) ->
                        ShellRequestKey(tabKey as String, screenKey as String) to
                            RouteReport(screen as Screen, own as Screen?)
                    },
                )
            },
        )

        private const val SAVED_PARTS = 4
    }
}
