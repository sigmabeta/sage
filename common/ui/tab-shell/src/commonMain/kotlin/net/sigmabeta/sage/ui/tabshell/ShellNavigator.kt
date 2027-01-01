package net.sigmabeta.sage.ui.tabshell

import androidx.compose.runtime.staticCompositionLocalOf
import cafe.adriel.voyager.core.screen.Screen

/**
 * A route in the shell: a tab plus an optional screen on that tab's stack (`null` for the tab's
 * root), and an optional [backStack] of screens below [screen].
 *
 * It is both where [ShellNavigator.navigateTo] goes and what [ShellNavigator.route] reports: the
 * active tab and its top screen, with `screen == null` while the tab is at its root (the route
 * never names the root screen itself). Targets compare by [Screen] equality, so give a
 * parameterised screen value equality (a data class) for a decoded target to equal the screen on
 * the stack.
 *
 * [backStack] is root-most first: the first screen above the tab root, ending with the immediate
 * parent of [screen]. When [screen] is not already on the tab's stack, [ShellNavigator.navigateTo]
 * builds the tab stack as root + [backStack] + [screen], so Back walks it one screen at a time; a
 * decoded deep-link target may set it. When [screen] is already on the stack, [navigateTo] returns
 * to that existing entry and keeps its stack below it instead of rebuilding. Route reports and the
 * visible [ShellNavigator.route] never include [backStack] (always empty), and it is not part of
 * URL encoding: it is navigation input, not route state. When [screen] is null the target is the
 * tab root and a non-empty [backStack] is ignored.
 *
 * Screen-key contract: a screen's key is its Voyager identity (saveable state, the per-screen
 * ViewModel store and the push de-duplication in [ShellNavigator.push]); a parameterised screen's
 * key must include its arguments (see `CODING_STANDARDS.md`, "Routes and URLs come from one pure
 * codec"), or two arguments share one store. Equality matching in [ShellNavigator.navigateTo] and
 * browser `popstate` still needs value equality for decoded targets. The same screen may be on
 * several tabs' stacks at once: its saved state is kept per tab.
 */
data class ShellTarget(
    val tabKey: String,
    val screen: Screen? = null,
    val backStack: List<Screen> = emptyList(),
)

/**
 * Navigation operations for screens and the shell, provided as [LocalShellNavigator] while
 * [SageTabShell] is composed.
 */
interface ShellNavigator {
    /**
     * Pushes [screen] onto the active tab's stack, unless its screen key is already on top (a
     * double-tap guard) or the top screen reports [screen] as its route (see [ReportShellRoute]). A
     * parameterised screen's key includes its arguments, so distinct arguments push onto the stack over
     * one another.
     *
     * Right after [selectTab] picks a tab for the first time its navigator is not registered yet,
     * so the push is queued and applied a frame later. Meanwhile the browser bridge gets no route
     * reports, so on the web `selectTab(new); push(s)` writes one history entry (`/new/s`), and
     * [back] runs the shell's own policy without asking the browser first.
     */
    fun push(screen: Screen)

    /**
     * Opens [screen] on the active tab without a second copy of it: back to it when the tab's stack
     * already holds it, else pushed on top of the stack as it is, like [push]. Use it for a page that can
     * be linked to from pages above it.
     *
     * An entry is that page when it has [screen]'s key, the tab's root included, or when it reports [screen]
     * as its route (see [ReportShellRoute]); the topmost one wins. It is returned to as it is now, with its
     * instance, its state, the route it reported and the stack below it. Already on top, nothing happens.
     *
     * The shell's own navigator does this, and queues the call as it queues a [push], looking at the stack
     * once the tab's navigator is registered. This default, for other implementations, only calls [push].
     */
    fun pushOrReturnTo(screen: Screen) = push(screen)

    /** Pops the active tab's stack; returns false at its root. */
    fun pop(): Boolean

    /**
     * Runs the shell's Back policy: pop the active tab, else at a non-home tab root select the
     * home tab, else hand Back to the host through `onOuterBack`.
     */
    fun back()

    /**
     * Selects the tab with [key]. Re-tapping the already selected tab pops it to its root; a
     * switch leaves the outgoing tab's stack intact and marks it to reopen at its root next time.
     */
    fun selectTab(key: String)

    /**
     * Switches to [target]'s tab when needed, then once that tab's navigator is registered brings
     * its stack to [ShellTarget.screen]. When the stack already holds an entry equal to that screen,
     * back to the topmost such entry, keeping its instance, state and the stack below it, whether
     * or not the target has a back stack. When the screen is not on the stack, a non-empty
     * [ShellTarget.backStack] builds root + back stack + screen, skipping adjacent duplicate screen
     * keys, so Back walks the chain one screen at a time; with an empty back stack it goes to the
     * root with the screen pushed. A null screen pops to the root (any back stack is ignored).
     *
     * An entry that called [ReportShellRoute] equals the screen it reported. When no entry does, one that
     * was opened as that screen is returned to as it is now, showing what it reported.
     */
    fun navigateTo(target: ShellTarget)

    /**
     * The visible route: the active tab and its top screen, `screen == null` at the tab's root. A screen
     * that called [ReportShellRoute] is given as what it reported, so this always matches the address.
     */
    val route: ShellTarget

    /** Whether the active tab's stack can pop. */
    val canPop: Boolean

    /**
     * The last address the browser applied, or null when there is none, as on a host without a browser. It is
     * snapshot state and set before the stack changes, also when the screen it names is on top already.
     */
    val address: ShellAddress? get() = null

    /**
     * Gives the active tab's stack the shape the window's width asks for: its root with [stack] above it. What
     * is open stays open, so this is not a navigation: the address stays, and no history entry is added for it.
     *
     * [open] is what the new top screen shows, for a list that takes over the item chosen in it, as if the
     * screen had called [ReportShellRoute] with it. Null leaves it as it is.
     *
     * In a narrow window a [ShellItemScreen] on top gets its list's entry behind it, so that Back shows the
     * list. That happens when [stack] has the list right below it, the list's entry isn't there yet, and the
     * item was beside its list until now or its entry was last shown in a wide window. It drops the entries
     * ahead, as any new entry does. An item that was opened in a narrow window keeps its history.
     *
     * A list that becomes a page again shows what it last reported when no item was beside it, such as a filter,
     * or itself. That is also the address its entry gets.
     *
     * Called from a screen, it does nothing unless that screen is on top. While a tab's navigator is not
     * registered yet it waits as [push] does, and is dropped if the tab is left meanwhile. This default, for
     * other implementations, does nothing.
     */
    fun rearrange(stack: List<Screen>, open: Screen? = null) = Unit

    /**
     * Opens [screen] in the place of the top screen, rewriting its history entry: another row chosen in a list
     * beside the open page. No Back then leads from a page to itself: when the entry behind is [screen]'s page
     * this goes back to it, and when the stack holds [screen] further down it returns to it there, as it is now.
     * The stack is searched as by [pushOrReturnTo]. A page found there is behind when the entry behind has the
     * address it reports now. When [screen] is on top already nothing happens.
     *
     * After a reload the entry behind can be [screen]'s page although the stack doesn't hold it. Going back then
     * shows [screen] itself, with what the app has put on it, over the stack its address has. That is for this
     * arrival only, and is forgotten if the browser arrives elsewhere or something else is opened first.
     * [address] is the page's in any case.
     *
     * Pages are told apart by screen key, so the screen shown can have another address than the entry gone back to,
     * such as another option. That entry is then rewritten to it. None is added, and those ahead stay.
     *
     * The browser goes back a moment later. Until then another call of this doesn't go back a second time, and the
     * last one counts: with the same page its [screen] is the one shown, and another page opens in place of the
     * first once that is reached. A call while a [back] is under way joins it when [screen] is the page that goes
     * to. Any other page is not joined: it opens in place at once, and is left when the browser arrives.
     *
     * Use it on a screen that has an address. Called from a screen, it does nothing unless that screen is on
     * top, and it waits and is dropped as [rearrange] is. This default, for other implementations, only calls
     * [push].
     */
    fun openInPlace(screen: Screen) = push(screen)
}

/** Provided by [SageTabShell] around the shell's chrome and screens; there is no useful default. */
val LocalShellNavigator = staticCompositionLocalOf<ShellNavigator> {
    error("No ShellNavigator provided — render screens inside SageTabShell.")
}

/** What a Back request means for the tab shell. */
internal enum class ShellBackAction {
    /** Pop the active tab's stack. */
    Pop,

    /** Leave a non-home tab root for the home tab. */
    SelectHome,

    /** Nothing left in the shell: hand Back to the host. */
    Outer,
}

/**
 * The shell's single Back policy: a pushed screen always pops inside the active tab; a non-home
 * tab root selects the home tab; the home tab root falls through to the host.
 */
internal fun shellBackActionFor(
    canPop: Boolean,
    currentTabKey: String,
    homeTabKey: String,
): ShellBackAction = when {
    canPop -> ShellBackAction.Pop
    currentTabKey != homeTabKey -> ShellBackAction.SelectHome
    else -> ShellBackAction.Outer
}

/**
 * Whether the platform Back handler should take Back: only at a non-home tab root
 * ([ShellBackAction.SelectHome]).
 *
 * A pushed screen is popped by Voyager's inner `Navigator` itself, and at the home root Back goes
 * to the system (on Android: predictive back-to-home, finishing the activity) instead of being
 * swallowed by the shell.
 */
internal fun shellPlatformBackEnabled(
    canPop: Boolean,
    currentTabKey: String,
    homeTabKey: String,
): Boolean = shellBackActionFor(canPop, currentTabKey, homeTabKey) == ShellBackAction.SelectHome

/**
 * Tracks whether the next route report should rewrite the current browser entry instead of
 * pushing a new one. An in-app Back ([ShellBackAction.Pop] or [ShellBackAction.SelectHome]) marks
 * it; the shell's route report consumes it.
 */
internal class ReplaceNextReport {
    var isMarked: Boolean = false
        private set

    fun mark() {
        isMarked = true
    }

    fun consume(): Boolean {
        val replace = isMarked
        isMarked = false
        return replace
    }
}

/** What re-tapping or selecting a nav item means for the current tab. */
internal enum class TabTap { PopToRoot, SwitchTab }

internal fun tabTapFor(currentTabKey: String, tappedTabKey: String): TabTap =
    if (currentTabKey == tappedTabKey) TabTap.PopToRoot else TabTap.SwitchTab

/**
 * The tab to draw for the [selected] one: the entry of [tabs] with its key, so a new list's label
 * applies at once. A [selected] tab the list no longer has stands for itself until the shell leaves
 * it.
 */
internal fun shownTabFor(tabs: List<ShellTab>, selected: ShellTab): ShellTab =
    tabs.firstOrNull { it.key == selected.key } ?: selected

/** The nav item selected while [activeScreen] is on top; a [TablessScreen] selects none. */
internal fun selectedNavKey(currentTabKey: String, activeScreen: Screen): String? =
    if (activeScreen is TablessScreen) null else currentTabKey

/**
 * The screen the shell treats as active: the top of the current tab's registered stack
 * ([registeredScreen]), or the tab's own [currentTabRoot] while that tab has no navigator yet.
 *
 * Registration is installed by a `DisposableEffect`, so a tab composed for the first time has no
 * navigator for the frame after it is selected; the route and chrome read its root meanwhile.
 */
internal fun activeScreenFor(
    currentTabRoot: Screen,
    registeredScreen: Screen?,
): Screen = registeredScreen ?: currentTabRoot

/** The visible route for [tab] with [activeScreen] on top; `screen` is null at the tab's root. */
internal fun shellRouteFor(tab: ShellTab, activeScreen: Screen): ShellTarget =
    ShellTarget(
        tabKey = tab.key,
        screen = activeScreen.takeUnless { it.key == tab.root.key },
    )

/** Identity of a route's tab and top screen; route reporting and top-bar re-expand key on this. */
internal fun shellRouteKey(tabKey: String, screenKey: String): String = "$tabKey/$screenKey"
