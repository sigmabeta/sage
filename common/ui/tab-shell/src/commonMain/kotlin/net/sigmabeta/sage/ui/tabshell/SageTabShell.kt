package net.sigmabeta.sage.ui.tabshell

import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import cafe.adriel.voyager.core.annotation.ExperimentalVoyagerApi
import cafe.adriel.voyager.core.screen.Screen
import cafe.adriel.voyager.navigator.LocalNavigatorSaver
import cafe.adriel.voyager.navigator.Navigator
import cafe.adriel.voyager.navigator.tab.TabNavigator
import net.sigmabeta.sage.list.WidthClass
import net.sigmabeta.sage.ui.composables.LocalAnimationScale
import net.sigmabeta.sage.ui.composables.ReExpandTopBarOnRouteChange
import net.sigmabeta.sage.ui.composables.TopBarScroll
import net.sigmabeta.sage.ui.composables.rememberTopBarScroll
import net.sigmabeta.sage.ui.composables.tabSwitchSpec
import net.sigmabeta.sage.ui.composables.tabSwitchTransition
import net.sigmabeta.sage.ui.navscaffold.SageNavScaffold
import net.sigmabeta.sage.ui.navscaffold.ShellChrome
import net.sigmabeta.sage.ui.navscaffold.TopBarCollapse
import net.sigmabeta.sage.webshell.BrowserNavigation
import net.sigmabeta.sage.webshell.ShellNavigation

/**
 * The Voyager tab shell: one [TabNavigator] of [tabs], each owning an inner Voyager [Navigator]
 * with [ShellTab.root] at the bottom, rendered inside [SageNavScaffold].
 *
 * - The selected tab is rendered with SAGE's tab-switch animation (`tabSwitchTransition`) and
 *   Voyager's saveable state keyed by the tab, as the sample does.
 * - A push or pop inside a tab slides like Voyager's `SlideTransition`, with each screen's saved
 *   state kept per tab; each screen is wrapped in `WithPerScreenViewModelStore`.
 * - Switching away from a tab leaves its stack intact during the exit animation and marks it to
 *   reopen at its root on the next entry; re-tapping the selected tab pops it to its root.
 * - The tab navigator's saved state holds only tab keys, restored from the current `tabs` by key,
 *   so recreating the host never has to parcel a [ShellTab] and its composable lambdas.
 * - [tabs] may change while the shell is shown: the selected tab is matched by key, so its label and
 *   icon follow the new list. When the list no longer has the selected tab, the shell selects the
 *   home tab and rewrites the browser entry. A tab that left the list is released with its view
 *   models and saved state once it is off screen, and starts fresh if it comes back.
 * - A [TablessScreen] on top of the active tab selects no nav item.
 * - [onRouteChanged] runs once for the initial route and once per visible route change (keyed by
 *   the tab and top screen keys, with the active-screen fallback during the registration lag);
 *   `ReExpandTopBarOnRouteChange` runs on the same key.
 * - The shell owns the top bar ([ShellTopBarOptions]), scrolling it with its [TopBarScroll]. Chrome
 *   and title come from the active top screen's [RequestShellChrome] and [ReportShellTitle]
 *   requests, else what it declares as a [ShellChromeScreen] (read during composition, so it
 *   applies from the screen's first frame), falling back to [defaultChrome] and the current tab's
 *   label. [SageNavScaffold] is the only gate on the top bar's visibility, so it animates.
 * - [LocalShellNavigator] is provided to every screen.
 * - Each tab has one shared `ViewModelStoreOwner`, scoped to its root, which every screen on the
 *   tab's stack can reach with [shellTabViewModelStoreOwner].
 * - When [LocalShellBrowserNavigation] provides a bridge, the shell reports each route as a
 *   [ShellTarget] and lets the bridge own Back while an app history entry exists behind the
 *   current one. Without a bridge nothing about navigation changes.
 *
 * [homeTabKey] must be one of [tabs]. [onOuterBack] is called when the shell's Back policy cannot
 * pop or select the home tab (see [shellBackActionFor]) for Back that reaches the shell: desktop
 * Back input, web and an explicit [ShellNavigator.back]. On Android, system Back at the home root
 * is left to the system (predictive back-to-home) and never reaches [onOuterBack].
 */
@OptIn(ExperimentalVoyagerApi::class)
@Composable
@Suppress("LongParameterList", "LongMethod")
fun SageTabShell(
    tabs: List<ShellTab>,
    widthClass: WidthClass,
    topBar: ShellTopBarOptions,
    modifier: Modifier = Modifier,
    homeTabKey: String = tabs.first().key,
    defaultChrome: ShellChrome = ShellChrome.Default,
    topBarCollapse: TopBarCollapse = TopBarCollapse.Always,
    snackbarHostState: SnackbarHostState? = null,
    bottomOverlay: (@Composable () -> Unit)? = null,
    onRouteChanged: (ShellTarget) -> Unit = {},
    onOuterBack: () -> Unit = {},
) {
    require(tabs.distinctBy { it.key }.size == tabs.size) {
        "Tab keys must be distinct: ${tabs.map { it.key }}"
    }
    val homeTab = tabs.firstOrNull { it.key == homeTabKey }
        ?: error("Home tab '$homeTabKey' is not one of the shell's tabs")
    val activeTabNavigator = rememberSaveable(saver = ShellActiveTabNavigator.Saver) {
        ShellActiveTabNavigator()
    }
    val chromeController = remember { ShellChromeController() }
    val browserNavigation = LocalShellBrowserNavigation.current

    val currentTabs = rememberUpdatedState(tabs)
    val tabNavigatorSaver = remember(currentTabs) {
        shellTabKeysNavigatorSaver(currentTabs)
    }
    CompositionLocalProvider(LocalNavigatorSaver provides tabNavigatorSaver) {
        TabNavigator(tab = homeTab) { tabNavigator ->
            val outerBack = rememberUpdatedState(onOuterBack)
            val currentHomeTabKey = rememberUpdatedState(homeTabKey)
            // One navigator for the shell's whole life: it reads the tabs when it needs them. A new
            // one for a changed list would lose the pending navigation and replace flag, and make
            // the browser bridge apply its URL again over the current stack.
            val navigation = remember(tabNavigator, activeTabNavigator) {
                DefaultShellNavigator(
                    tabNavigator = tabNavigator,
                    tabs = { currentTabs.value },
                    activeTabNavigator = activeTabNavigator,
                    homeTabKey = { currentHomeTabKey.value },
                ) {
                    outerBack.value()
                }
            }
            val back = remember(navigation) { navigation::back }

            val currentTab = shownTabFor(tabs, tabNavigator.current as ShellTab)
            val activeNavigator = activeTabNavigator.navigatorFor(currentTab.key)
            val activeScreen = activeScreenFor(
                currentTabRoot = currentTab.root,
                registeredScreen = activeNavigator?.lastItem,
            )
            val route = shellRouteFor(currentTab, activeScreen)
            val routeKey = shellRouteKey(currentTab.key, activeScreen.key)
            val topBarScroll = rememberTopBarScroll()
            // Requests are filed under the active tab and screen.
            val requestKey = ShellRequestKey(currentTab.key, activeScreen.key)
            val chrome = chromeController.chromeFor(requestKey, activeScreen, defaultChrome)
            val reportedTitle = chromeController.titleFor(requestKey, activeScreen)
            val canPop = activeNavigator?.canPop == true
            val platformBack = LocalShellPlatformBack.current

            // Android stays out of the way while Voyager's inner Navigator pops a pushed screen
            // itself, and at the home root so the system handles Back (predictive back-to-home);
            // at a non-home tab root the handler owns Back and runs the shell's policy.
            platformBack.Handler(
                enabled = shellPlatformBackEnabled(canPop, currentTab.key, homeTabKey),
                onBack = back,
            )

            // Browser history bridge (null on Android/desktop): the bridge applies the loaded URL once
            // the shell's navigators exist, and the shell reports each route after navigations.
            LaunchedEffect(browserNavigation, navigation) {
                if (browserNavigation != null) {
                    navigation.attachBrowser(browserNavigation)
                    browserNavigation.onShellReady(navigation.browserShell)
                }
            }
            DisposableEffect(browserNavigation, navigation) {
                onDispose { browserNavigation?.onShellDisposed() }
            }

            val reportRoute by rememberUpdatedState(onRouteChanged)
            LaunchedEffect(routeKey) {
                reportRoute(route)
            }
            // The browser report also re-runs when a pending navigation settles: applying a target
            // with no screen leaves the route key unchanged, and its report was suppressed while
            // pending.
            val navigationSettled = navigation.pending == null
            LaunchedEffect(routeKey, browserNavigation, navigationSettled, navigation.entryRewrites) {
                // Read again: a loaded URL may have started a navigation since this was composed, and
                // the bridge would ignore the report but the replace flag would be used up.
                if (navigationSettled && navigation.pending == null) {
                    val push = !navigation.consumeReplaceReport()
                    browserNavigation?.onRouteChanged(route = route, push = push)
                }
            }
            ReExpandTopBarOnRouteChange(topBarScroll, routeKey)

            val selectedTabRemoved = tabs.none { it.key == currentTab.key }
            LaunchedEffect(navigation, selectedTabRemoved) {
                if (selectedTabRemoved) navigation.leaveRemovedTab()
            }

            // A tab composed for the first time registers its inner navigator one frame after it is
            // selected; apply the pending navigation once that registration lands.
            val pendingTabKey = navigation.pending?.tabKey
            LaunchedEffect(pendingTabKey, activeNavigator, currentTab.key) {
                if (pendingTabKey == currentTab.key) {
                    navigation.applyPending()
                }
            }

            CompositionLocalProvider(
                // Restore Voyager's default saver for everything the tab navigator's content
                // composes, so a nested Navigator in a top bar, overlay or screen keeps its own
                // stack instead of using the tab-key saver.
                LocalNavigatorSaver provides DefaultNavigatorSaver,
                LocalShellNavigator provides navigation,
                LocalShellChrome provides chromeController,
                LocalShellActiveTabNavigator provides activeTabNavigator,
            ) {
                SageTabShellChrome(
                    navItems = tabs.map { it.navItem },
                    selectedKey = selectedNavKey(currentTab.key, activeScreen),
                    widthClass = widthClass,
                    topBar = topBar,
                    title = reportedTitle,
                    fallbackTitle = currentTab.navItem.label,
                    modifier = platformBack.wrap(modifier, back),
                    canPop = canPop,
                    chrome = chrome,
                    topBarScroll = topBarScroll,
                    topBarCollapse = topBarCollapse,
                    snackbarHostState = snackbarHostState,
                    bottomOverlay = bottomOverlay,
                    onSelect = { key -> navigation.selectTab(key) },
                    onBack = back,
                    onMenu = { topBar.onMenu?.invoke(navigation) },
                ) {
                    ShellCurrentTab(tabNavigator, tabs.mapTo(mutableSetOf()) { it.key })
                }
            }
        }
    }
}

/**
 * The selected tab's content, animated on switch with SAGE's tab-switch transition while keeping
 * Voyager's saveable-state contract for each tab's inner stack and saved state.
 *
 * A tab that is no longer among [tabKeys] is released once it has left composition. Its saved state is
 * in a holder of the shell's own, because Voyager's could only be cleared by the start of the tab's key.
 */
@Composable
private fun ShellCurrentTab(tabNavigator: TabNavigator, tabKeys: Set<String>) {
    val activeTabNavigator = LocalShellActiveTabNavigator.current
    val tabStates = rememberSaveableStateHolder()
    val currentKey = tabNavigator.current.key
    LaunchedEffect(activeTabNavigator, tabKeys, currentKey, activeTabNavigator.composedTabs) {
        activeTabNavigator.releaseTabsExcept(tabKeys + currentKey, tabStates::removeState)
    }
    val animationScale = LocalAnimationScale.current
    val spec = remember(animationScale) { tabSwitchSpec(animationScale) }
    val density = LocalDensity.current
    AnimatedContent(
        targetState = tabNavigator.current,
        contentKey = { it.key },
        transitionSpec = { tabSwitchTransition(spec, density) },
        label = "TabSwitch",
    ) { tab ->
        // Back on a tab that is being left would act on the new one, and at its root leave the app.
        val isLeaving = tab.key != tabNavigator.current.key
        Box(if (isLeaving) Modifier.ignoreInput() else Modifier, propagateMinConstraints = true) {
            tabNavigator.saveableState("currentTab", tab) {
                tabStates.SaveableStateProvider(tab.key) {
                    tab.Content()
                }
            }
        }
    }
}

/**
 * A navigation waiting for [tabKey]'s inner navigator to register.
 *
 * With [rebuild] (from [ShellNavigator.navigateTo]) the tab's stack is first brought to [target]
 * with [backStack] below it (null [target]: the tab's root). [pushes] are [ShellNavigator.push]
 * calls made while the tab had no navigator yet; they are pushed afterwards, never treated as the
 * target.
 */
private data class PendingNavigation(
    val tabKey: String,
    val rebuild: Boolean,
    val target: Screen?,
    val pushes: List<Screen>,
    val backStack: List<Screen> = emptyList(),
)

/**
 * The shell's navigation operations, shared by tab taps, screens and external routes.
 *
 * All of them mutate the same two navigators, so the nav chrome, a pushed screen's calls and a deep
 * target cannot drift apart.
 */
private class DefaultShellNavigator(
    private val tabNavigator: TabNavigator,
    private val tabs: () -> List<ShellTab>,
    private val activeTabNavigator: ShellActiveTabNavigator,
    private val homeTabKey: () -> String,
    private val onOuterBack: () -> Unit,
) : ShellNavigator {
    /**
     * The navigation waiting for its tab's inner navigator to register. Set by [navigateTo] and by
     * a [push] into a tab that is not composed yet; cleared by [applyPending] or a tab tap.
     */
    var pending: PendingNavigation? by mutableStateOf(null)
        private set

    private val replaceNextReport = ReplaceNextReport()

    /**
     * Counts the browser entries that must be rewritten although the route may be the same as before.
     * The route report runs again for each.
     */
    var entryRewrites: Int by mutableIntStateOf(0)
        private set

    /** This navigator as the browser bridge sees it; kept off the public [ShellNavigator]. */
    val browserShell: ShellNavigation<ShellTarget> = object : ShellNavigation<ShellTarget> {
        override fun navigateTo(route: ShellTarget) {
            if (tabFor(route.tabKey) == null) {
                openHomeForRemovedTab()
            } else {
                this@DefaultShellNavigator.navigateTo(route)
            }
        }

        override val isExternalNavigationPending: Boolean
            get() = pending != null
    }

    /** Consumes the replace flag; the route report effect calls this once per report. */
    fun consumeReplaceReport(): Boolean = replaceNextReport.consume()

    /** Installs the host's browser bridge so Back lets it own the request first. */
    fun attachBrowser(browserNavigation: BrowserNavigation<ShellTarget>) {
        backHook = { pending == null && browserNavigation.onBackRequested() }
    }

    private val currentTab: ShellTab
        get() = shownTabFor(tabs(), tabNavigator.current as ShellTab)

    private fun tabFor(key: String): ShellTab? = tabs().firstOrNull { it.key == key }

    override fun push(screen: Screen) {
        val tabKey = currentTab.key
        val navigator = activeTabNavigator.navigatorFor(tabKey)
        if (navigator == null) {
            // The tab was just selected for the first time and registers next frame: queue it.
            val queued = pending?.takeIf { it.tabKey == tabKey }
            pending = queued?.copy(pushes = queued.pushes + screen)
                ?: PendingNavigation(
                    tabKey = tabKey,
                    rebuild = false,
                    target = null,
                    pushes = listOf(screen),
                )
            return
        }
        pushUnlessOnTop(navigator, screen)
    }

    override fun pop(): Boolean {
        val navigator = activeTabNavigator.navigatorFor(currentTab.key) ?: return false
        val canPop = navigator.canPop
        if (canPop) navigator.pop()
        return canPop
    }

    /**
     * Hook for browser history to own Back first, before the shell's policy runs. Returns true
     * when the bridge took the request (it will apply the resulting popstate).
     */
    private var backHook: (() -> Boolean)? = null

    override fun back() {
        if (backHook?.invoke() == true) return
        when (
            shellBackActionFor(
                canPop = canPop,
                currentTabKey = currentTab.key,
                homeTabKey = homeTabKey(),
            )
        ) {
            ShellBackAction.Pop -> {
                replaceNextReport.mark()
                pop()
            }

            ShellBackAction.SelectHome -> {
                replaceNextReport.mark()
                selectTab(homeTabKey())
            }

            ShellBackAction.Outer -> onOuterBack()
        }
    }

    override fun selectTab(key: String) {
        val target = tabFor(key) ?: return
        // A tab tap supersedes a navigation still waiting for its tab.
        pending = null
        val current = currentTab
        when (tabTapFor(current.key, target.key)) {
            TabTap.PopToRoot -> activeTabNavigator.navigatorFor(current.key)?.popAll()
            TabTap.SwitchTab -> switchTab(from = current, to = target)
        }
    }

    /**
     * Selects the home tab because the host's tab list no longer has the selected one. The route
     * report rewrites the browser entry, whose URL names a tab that is gone.
     */
    fun leaveRemovedTab() {
        replaceNextReport.mark()
        selectTab(homeTabKey())
    }

    /**
     * Opens the home tab's root for a browser entry that names a tab the host's list no longer has, and
     * has the entry rewritten to it.
     */
    private fun openHomeForRemovedTab() {
        replaceNextReport.mark()
        entryRewrites++
        navigateTo(ShellTarget(homeTabKey()))
    }

    override fun navigateTo(target: ShellTarget) {
        val tab = tabFor(target.tabKey) ?: return
        pending = PendingNavigation(
            tabKey = tab.key,
            rebuild = true,
            target = target.screen,
            pushes = emptyList(),
            backStack = target.backStack,
        )
        val current = currentTab
        if (current.key != tab.key) {
            switchTab(from = current, to = tab)
            return
        }
        // Same tab: the navigator is already registered, so apply now instead of waiting for the
        // pending-navigation effect.
        applyPending()
    }

    /**
     * Leaves [from] (marked to reopen at its root) for [to].
     *
     * A [to] that still has a navigator is still composed, its exit animation running: it is
     * revived rather than recomposed, so the reset its own earlier departure marked would never be
     * applied by composition and would linger for a later state restore. That mark is dropped.
     */
    private fun switchTab(from: ShellTab, to: ShellTab) {
        activeTabNavigator.resetToRootOnNextEntry(from.key)
        if (activeTabNavigator.navigatorFor(to.key) != null) {
            activeTabNavigator.clearRootReset(to.key)
        }
        tabNavigator.current = to
    }

    /** Applies the pending navigation once its tab's navigator is available. */
    fun applyPending() {
        val next = pending ?: return
        val navigator = activeTabNavigator.navigatorFor(next.tabKey) ?: return
        pending = null
        if (next.rebuild) showOnStack(navigator, next.target, next.backStack)
        next.pushes.forEach { pushUnlessOnTop(navigator, it) }
    }

    /**
     * Brings [navigator]'s stack to [screen]. When the stack already holds an entry equal to
     * [screen], back to the topmost such entry, keeping its instance, its state and the stack below
     * it whether or not [backStack] is set (so a browser Back/Forward popstate to an existing deep
     * screen does not rebuild it). Otherwise, when [backStack] is non-empty, build root + [backStack]
     * + [screen], skipping adjacent duplicate screen keys, so Back pops one screen at a time; with
     * an empty [backStack], to the root with [screen] pushed on it. A null [screen] means the tab's
     * root and ignores [backStack].
     *
     * Entries match by equality, so a decoded target equal to a stack entry returns to it and keeps
     * its instance and state. Screen keys include a parameterised screen's arguments, so distinct
     * arguments also have distinct identity.
     */
    private fun showOnStack(
        navigator: Navigator,
        screen: Screen?,
        backStack: List<Screen>,
    ) {
        if (screen == null) {
            navigator.popAll()
            return
        }
        if (navigator.items.any { it == screen }) {
            navigator.popUntil { it == screen }
            return
        }
        navigator.popAll()
        if (backStack.isNotEmpty()) {
            (backStack + screen).forEach { pushUnlessOnTop(navigator, it) }
        } else {
            pushUnlessOnTop(navigator, screen)
        }
    }

    private fun pushUnlessOnTop(navigator: Navigator, screen: Screen) {
        if (navigator.lastItem.key != screen.key) {
            navigator.push(screen)
        }
    }

    override val route: ShellTarget
        get() {
            val tab = currentTab
            val activeScreen = activeScreenFor(
                currentTabRoot = tab.root,
                registeredScreen = activeTabNavigator.navigatorFor(tab.key)?.lastItem,
            )
            return shellRouteFor(tab, activeScreen)
        }

    override val canPop: Boolean
        get() = activeTabNavigator.navigatorFor(currentTab.key)?.canPop == true
}
