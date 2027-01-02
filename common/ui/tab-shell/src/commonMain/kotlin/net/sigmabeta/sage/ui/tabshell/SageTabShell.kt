package net.sigmabeta.sage.ui.tabshell

import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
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
import net.sigmabeta.sage.ui.composables.TopBarScroll
import net.sigmabeta.sage.ui.composables.rememberTopBarScroll
import net.sigmabeta.sage.ui.composables.tabSwitchSpec
import net.sigmabeta.sage.ui.composables.tabSwitchTransition
import net.sigmabeta.sage.ui.navscaffold.SageNavScaffold
import net.sigmabeta.sage.ui.navscaffold.ShellChrome
import net.sigmabeta.sage.ui.navscaffold.ShellScreenArea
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
 *   the top bar comes back on the same key, and when a
 *   screen asks with [ReExpandShellTopBarOnChange].
 * - The shell owns the top bar ([ShellTopBarOptions]), scrolling it with its [TopBarScroll]. Chrome
 *   and title come from the active top screen's [RequestShellChrome] and [ReportShellTitle]
 *   requests, else what it declares as a [ShellChromeScreen] (read during composition, so it
 *   applies from the screen's first frame), falling back to [defaultChrome] and the current tab's
 *   label. [SageNavScaffold] is the only gate on the bars' visibility, so they animate.
 * - Each screen is laid out beside the bars of its own chrome ([ShellScreenArea]), also while it slides
 *   in or out as the bars come and go.
 * - [LocalShellNavigator] is provided to every screen.
 * - Each tab has one shared `ViewModelStoreOwner`, scoped to its root, which every screen on the
 *   tab's stack can reach with [shellTabViewModelStoreOwner].
 * - A screen that shows another route in place says so with [ReportShellRoute]: the route changes
 *   without a navigation, so [onRouteChanged] does not run.
 * - An item shown beside its list in a wide window ([ShellItemScreen]) shares one history entry with it. A
 *   screen gives the stack the shape its width asks for with [ShellNavigator.rearrange], and follows
 *   addresses the browser applies with [ShellNavigator.address].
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
    val routeReports = rememberSaveable(saver = ShellRouteReports.Saver) { ShellRouteReports() }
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
            val isWide = rememberUpdatedState(widthClass == WidthClass.EXPANDED)
            // One navigator for the shell's whole life: it reads the tabs when it needs them. A new
            // one for a changed list would lose the pending navigation and replace flag, and make
            // the browser bridge apply its URL again over the current stack.
            val navigation = remember(tabNavigator, activeTabNavigator, routeReports) {
                DefaultShellNavigator(
                    tabNavigator = tabNavigator,
                    tabs = { currentTabs.value },
                    activeTabNavigator = activeTabNavigator,
                    routeReports = routeReports,
                    homeTabKey = { currentHomeTabKey.value },
                    isWide = { isWide.value },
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
            val route = routeReports.routeFor(currentTab, activeScreen)
            val routeKey = shellRouteKey(currentTab.key, activeScreen.key)
            val lastShown = remember { LastShownRoute() }
            val isSharedPaneSwap = lastShown.tabKey == currentTab.key &&
                sharedListPaneSwap(lastShown.screen, activeScreen, widthClass)
            SideEffect { lastShown.record(currentTab.key, activeScreen) }
            val topBarScroll = rememberTopBarScroll()
            val topBarRequests = remember { ShellTopBarRequests() }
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
                }
            }
            DisposableEffect(browserNavigation, navigation) {
                onDispose {
                    browserNavigation?.onShellDisposed()
                    navigation.forgetGoingBack()
                }
            }

            LaunchedEffect(navigation, isWide.value) {
                if (isWide.value) navigation.history.onWide()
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
                    val isReported = navigation.entryOwner.report(requestKey, route)
                    // The screen may have reported since this was composed. Its entry is added first even
                    // so: a report of the previous entry's address would otherwise leave it without one.
                    val reported = routeReports.routeFor(currentTab, activeScreen)
                    if (isReported && reported != route) {
                        navigation.history.report(reported, push = false, activeScreen.key)
                    }
                }
            }
            LaunchedEffect(navigation, navigation.nextInPlace) { navigation.openNextInPlace() }
            ReExpandShellTopBar(topBarScroll, routeKey, isSharedPaneSwap, topBarRequests)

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
                LocalShellDefaultChrome provides defaultChrome,
                LocalShellActiveTabNavigator provides activeTabNavigator,
                LocalShellRouteReporter provides navigation,
                LocalShellStackEdits provides navigation,
                LocalShellRouteReports provides routeReports,
                LocalShellTopBarScroll provides topBarScroll,
                LocalShellTopBarRequests provides topBarRequests,
                LocalShellWidthClass provides widthClass,
                LocalShellActiveTabKey provides tabNavigator.current.key,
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
                    contentKeepsClear = false,
                ) {
                    ShellCurrentTab(tabNavigator, tabs.mapTo(mutableSetOf()) { it.key })
                }
            }
        }
    }
}

/** The tab and screen shown before the current composition, to tell a shared-pane swap from a route change. */
private class LastShownRoute {
    var tabKey: String? = null
    var screen: Screen? = null

    fun record(tabKey: String, screen: Screen) {
        this.tabKey = tabKey
        this.screen = screen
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
    val routeReports = LocalShellRouteReports.current
    val topBarScroll = LocalShellTopBarScroll.current
    val tabStates = rememberSaveableStateHolder()
    val currentKey = tabNavigator.current.key
    LaunchedEffect(activeTabNavigator, tabKeys, currentKey, activeTabNavigator.composedTabs) {
        activeTabNavigator.releaseTabsExcept(tabKeys + currentKey) { tabKey ->
            tabStates.removeState(tabKey)
            routeReports.retainStack(tabKey, screenKeys = emptySet())
        }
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
        Box(if (isLeaving) Modifier.inert(topBarScroll) else Modifier, propagateMinConstraints = true) {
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
 * with [backStack] below it (null [target]: the tab's root). [pushes] are [ShellNavigator.push] and
 * [ShellNavigator.pushOrReturnTo] calls made while the tab had no navigator yet; they are applied
 * afterwards, never treated as the target. [edits] come last. [origin] is who asked. [instance] is the
 * screen to show for [target] when no entry of the stack equals it, if that isn't [target] itself.
 */
private data class PendingNavigation(
    val tabKey: String,
    val rebuild: Boolean,
    val target: Screen?,
    val pushes: List<PendingPush>,
    val backStack: List<Screen> = emptyList(),
    val origin: NavigationOrigin = NavigationOrigin.App,
    val edits: List<PendingEdit> = emptyList(),
    val instance: Screen? = null,
)

/** A change of the stack that [caller] asked for, dropped if it is not the top screen by then. */
private class PendingEdit(val caller: ShellRequestKey, val apply: (ShellTab, Navigator) -> Unit)

/** A [screen] to push, or with [returnToOpen] to go back to when the stack already holds it. */
private data class PendingPush(val screen: Screen, val returnToOpen: Boolean)

/** Who asked for a navigation. */
private enum class NavigationOrigin {
    App,

    /** The browser: the address the page was loaded with, or a history entry of a tab not shown now. */
    Address,

    /** The browser, moving from the active tab's history entry to another entry of the same tab. */
    SameTabEntry,
}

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
    private val routeReports: ShellRouteReports,
    private val homeTabKey: () -> String,
    private val isWide: () -> Boolean,
    private val onOuterBack: () -> Unit,
) : ShellNavigator,
    ShellRouteReporter,
    ShellStackEdits {
    /**
     * The navigation waiting for its tab's inner navigator to register. Set by [navigateTo] and by
     * a [push] into a tab that is not composed yet; cleared by [applyPending] or a tab tap.
     */
    var pending: PendingNavigation? by mutableStateOf(null)
        private set

    val history = ShellHistory(rootKeyOf = { tabFor(it)?.root?.key }, isWide = isWide)

    /** Whose the current history entry is, and the route reports still due. */
    val entryOwner = ShellEntryOwner(history)

    private val stackEditor = ShellStackEditor(
        routeReports = routeReports,
        history = history,
        entryOwner = entryOwner,
        isWide = isWide,
        // One that is under way goes to the same entry. A second would go past it.
        goBack = { isBackDue || requestBack() },
    )

    /** See [ShellStackEditor.nextInPlace]. */
    val nextInPlace: Screen? get() = stackEditor.nextInPlace

    override var address: ShellAddress? by mutableStateOf(null)
        private set

    /**
     * Counts the browser entries that must be rewritten although the route may be the same as before.
     * The route report runs again for each.
     */
    var entryRewrites: Int by mutableIntStateOf(0)
        private set

    private var browser: BrowserNavigation<ShellTarget>? = null

    /** Whether the browser was asked to go back and has not arrived anywhere since. */
    private var isBackDue: Boolean = false

    /** True while the browser opens the address the page was loaded with. */
    private var isLoading: Boolean = false

    /** This navigator as the browser bridge sees it; kept off the public [ShellNavigator]. */
    val browserShell: ShellNavigation<ShellTarget> = object : ShellNavigation<ShellTarget> {
        override fun navigateTo(route: ShellTarget) {
            isBackDue = false
            val instance = stackEditor.arriveAt(route)
            val isTabGone = tabFor(route.tabKey) == null
            onAddress(if (isTabGone) ShellTarget(homeTabKey()) else route.copy(backStack = emptyList()))
            if (isTabGone) {
                openHomeForRemovedTab()
            } else {
                val isSameTabEntry = !isLoading && route.tabKey == currentTab.key
                // In a wide window an item is beside its list, not a page to go back to.
                val pages = route.backStack.filterNot { isWide() && it.isBesideList }
                val origin = if (isSameTabEntry) NavigationOrigin.SameTabEntry else NavigationOrigin.Address
                navigateTo(route.copy(backStack = pages), origin, instance)
            }
        }

        override val isExternalNavigationPending: Boolean
            get() = pending != null
    }

    private fun onAddress(target: ShellTarget) {
        history.onAddress(target)
        address = ShellAddress(target, from = if (isLoading) null else route)
    }

    /** Installs the host's browser bridge, so Back lets it own the request first, and opens its address. */
    fun attachBrowser(browserNavigation: BrowserNavigation<ShellTarget>) {
        browser = browserNavigation
        history.attach(browserNavigation)
        forgetGoingBack()
        isBackDue = false
        backHook = { pending == null && requestBack() }
        isLoading = true
        try {
            browserNavigation.onShellReady(browserShell)
        } finally {
            isLoading = false
        }
    }

    private fun requestBack(): Boolean {
        val wasBackDue = isBackDue
        // Set first: a host may arrive within the call, and that clears it.
        isBackDue = true
        val isGoingBack = browser?.onBackRequested() == true
        if (!isGoingBack) isBackDue = wasBackDue
        return isGoingBack
    }

    fun forgetGoingBack() = stackEditor.forgetGoingBack()

    /** Opens what was asked for while the shell went back to the page shown now. */
    fun openNextInPlace() {
        nextInPlace?.let { openInPlace(it) }
    }

    override fun isShown(requestKey: ShellRequestKey): Boolean {
        val tab = currentTab
        return pending == null && requestKey == ShellRequestKey(tab.key, activeScreenOf(tab).key)
    }

    override fun reportRoute(requestKey: ShellRequestKey, screen: Screen) {
        if (!isShown(requestKey)) return
        val before = route
        routeReports.record(currentTab, requestKey.screenKey, screen)
        // Written at once, so that the entry says what was recorded even if the shell moves on before it
        // recomposes. A screen with no entry of its own yet gets it from the shell's route report.
        val after = route
        if (after != before && entryOwner.isOwner(requestKey)) {
            history.report(after, push = false, requestKey.screenKey)
        }
    }

    private val currentTab: ShellTab
        get() = shownTabFor(tabs(), tabNavigator.current as ShellTab)

    private fun tabFor(key: String): ShellTab? = tabs().firstOrNull { it.key == key }

    override fun push(screen: Screen) = pushOrQueue(PendingPush(screen, returnToOpen = false))

    override fun pushOrReturnTo(screen: Screen) = pushOrQueue(PendingPush(screen, returnToOpen = true))

    private fun pushOrQueue(push: PendingPush) {
        forgetGoingBack()
        val tabKey = currentTab.key
        val navigator = activeTabNavigator.navigatorFor(tabKey)
        if (navigator == null) {
            // The tab was just selected for the first time and registers next frame: queue it.
            val queued = pending?.takeIf { it.tabKey == tabKey }
            pending = queued?.copy(pushes = queued.pushes + push)
                ?: PendingNavigation(
                    tabKey = tabKey,
                    rebuild = false,
                    target = null,
                    pushes = listOf(push),
                )
            return
        }
        applyPush(navigator, push)
    }

    override fun rearrange(stack: List<Screen>, open: Screen?) = rearrange(activeKey, stack, open)

    override fun rearrange(caller: ShellRequestKey, stack: List<Screen>, open: Screen?) =
        edit(caller) { tab, navigator -> stackEditor.rearrange(tab, navigator, stack, open) }

    override fun openInPlace(screen: Screen) = openInPlace(activeKey, screen)

    override fun openInPlace(caller: ShellRequestKey, screen: Screen) =
        edit(caller) { tab, navigator -> stackEditor.openInPlace(tab, navigator, screen) }

    /** Applies [change] to the active tab's stack for [caller], once the tab is ready and if it is on top then. */
    private fun edit(caller: ShellRequestKey, change: (ShellTab, Navigator) -> Unit) {
        val tab = currentTab
        if (caller.tabKey != tab.key) return
        val navigator = activeTabNavigator.navigatorFor(tab.key)
        val waiting = pending
        if (waiting == null && navigator != null) {
            if (isShown(caller)) change(tab, navigator)
            return
        }
        val edit = PendingEdit(caller, change)
        // Part of what waits for the tab, so that whatever supersedes that drops this too.
        pending = waiting?.copy(edits = waiting.edits + edit)
            ?: PendingNavigation(tab.key, rebuild = false, target = null, pushes = emptyList(), edits = listOf(edit))
    }

    private val activeKey: ShellRequestKey
        get() = currentTab.let { tab -> ShellRequestKey(tab.key, activeScreenOf(tab).key) }

    override fun pop(): Boolean {
        forgetGoingBack()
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
                entryOwner.replaceNext()
                pop()
            }

            ShellBackAction.SelectHome -> {
                entryOwner.replaceNext()
                selectTab(homeTabKey())
            }

            ShellBackAction.Outer -> onOuterBack()
        }
    }

    override fun selectTab(key: String) {
        val target = tabFor(key) ?: return
        // A tab tap supersedes a navigation still waiting for its tab.
        pending = null
        forgetGoingBack()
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
        entryOwner.replaceNext()
        selectTab(homeTabKey())
    }

    /** Has the route report rewrite the current browser entry, also when the route stays the same. */
    private fun rewriteEntry() {
        entryOwner.replaceNext()
        entryRewrites++
    }

    /**
     * Opens the home tab's root for a browser entry that names a tab the host's list no longer has, and
     * has the entry rewritten to it.
     */
    private fun openHomeForRemovedTab() {
        rewriteEntry()
        navigateTo(ShellTarget(homeTabKey()))
    }

    override fun navigateTo(target: ShellTarget) {
        forgetGoingBack()
        navigateTo(target, NavigationOrigin.App)
    }

    private fun navigateTo(target: ShellTarget, origin: NavigationOrigin, instance: Screen? = null) {
        val tab = tabFor(target.tabKey) ?: return
        pending = PendingNavigation(
            tabKey = tab.key,
            rebuild = true,
            target = target.screen,
            pushes = emptyList(),
            backStack = target.backStack,
            origin = origin,
            instance = instance,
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
        if (next.rebuild) showOnStack(navigator, next)
        if (next.origin != NavigationOrigin.App) history.onAddressShown(navigator.lastItem.key)
        next.pushes.forEach { applyPush(navigator, it) }
        next.edits.filter { isShown(it.caller) }.forEach { it.apply(currentTab, navigator) }
    }

    /**
     * Brings [navigator]'s stack to [next]'s target. When the stack already holds an entry for it (see
     * [ShellRouteReports.entryFor]), back to that entry, keeping its instance, its state and the stack
     * below it whether or not there is a back stack (so a browser Back/Forward popstate to an existing
     * deep screen does not rebuild it). Otherwise build root + back stack + target, skipping adjacent
     * duplicate screen keys, so Back pops one screen at a time. A null target means the tab's root and
     * ignores the back stack.
     *
     * Entries match by equality, so a decoded target equal to a stack entry returns to it and keeps
     * its instance and state. Screen keys include a parameterised screen's arguments, so distinct
     * arguments also have distinct identity.
     *
     * The browser may name the address an entry was opened with although the entry has reported another
     * since. It is shown as it is, and the browser's entry is rewritten to the address it has now.
     */
    private fun showOnStack(navigator: Navigator, next: PendingNavigation) {
        val isFromBrowser = next.origin != NavigationOrigin.App
        val tab = tabFor(next.tabKey) ?: currentTab
        // Only a screen that reported the root's address can be meant instead of the root itself.
        val mayMeanEntry = isFromBrowser && navigator.items.any { routeReports.hasReport(tab.key, it) }
        if (next.target == null && !mayMeanEntry) {
            navigator.popAll()
            return
        }
        val leaveTop = next.origin == NavigationOrigin.SameTabEntry
        val named = routeReports.entryFor(tab, navigator.items, next.target, leaveTop)
        val entry = named ?: navigator.items.firstOrNull { it === next.instance }
        if (entry == null) {
            navigator.popAll()
            (next.backStack + listOfNotNull(next.instance ?: next.target)).forEach { pushUnlessOnTop(navigator, it) }
            // It may have another address. The entry reached gets that one, and those ahead stay.
            if (next.instance != null && next.instance != next.target) rewriteEntry()
            return
        }
        navigator.popUntil { it === entry }
        val isOutdated = (named == null || routeReports.hasReport(tab.key, entry)) &&
            routeReports.routeFor(tab, entry).screen != next.target
        if (isFromBrowser && isOutdated) rewriteEntry()
    }

    private fun applyPush(navigator: Navigator, push: PendingPush) {
        val tabKey = currentTab.key
        val isPage = { entry: Screen -> routeReports.isPage(tabKey, entry, push.screen) }
        if (push.returnToOpen && navigator.items.any(isPage)) {
            // Like any return to an entry the app asked for, the route report adds its history entry.
            navigator.popUntil(isPage)
        } else {
            pushUnlessOnTop(navigator, push.screen)
        }
    }

    /** Pushes [screen] unless it is on top already, by its key or as what the top screen reports. */
    private fun pushUnlessOnTop(navigator: Navigator, screen: Screen) {
        val top = navigator.lastItem
        val isReported = routeReports.hasReport(currentTab.key, top) &&
            routeReports.routeFor(currentTab, top).screen == screen
        if (top.key != screen.key && !isReported) {
            navigator.push(screen)
        }
    }

    private fun activeScreenOf(tab: ShellTab): Screen = activeScreenFor(
        currentTabRoot = tab.root,
        registeredScreen = activeTabNavigator.navigatorFor(tab.key)?.lastItem,
    )

    override val route: ShellTarget
        get() = currentTab.let { tab -> routeReports.routeFor(tab, activeScreenOf(tab)) }

    override val canPop: Boolean
        get() = activeTabNavigator.navigatorFor(currentTab.key)?.canPop == true
}
