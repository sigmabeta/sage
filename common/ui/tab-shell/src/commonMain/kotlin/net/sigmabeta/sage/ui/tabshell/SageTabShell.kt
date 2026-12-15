package net.sigmabeta.sage.ui.tabshell

import androidx.compose.animation.AnimatedContent
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import cafe.adriel.voyager.core.screen.Screen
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

/**
 * The [TopBarScroll] the shell uses for its [SageNavScaffold], provided to [SageTabShell]'s `topBar`
 * slot so the top bar can wire its collapse behaviour and nested scroll. Read it inside `topBar`:
 *
 * ```kotlin
 * SageTabShell(
 *     tabs = tabs,
 *     widthClass = widthClass,
 *     topBar = {
 *         val scroll = LocalShellTopBarScroll.current
 *         SageTopBar(title = title, scroll = scroll, leading = ..., visible = chrome.showTopBar)
 *     },
 *     ...
 * )
 * ```
 *
 * The shell already calls `ReExpandTopBarOnRouteChange` on this scroll for every route change.
 */
val LocalShellTopBarScroll = staticCompositionLocalOf<TopBarScroll> {
    error("No TopBarScroll provided — read LocalShellTopBarScroll inside SageTabShell's topBar.")
}

/**
 * The Voyager tab shell: one [TabNavigator] of [tabs], each owning an inner Voyager [Navigator]
 * with [ShellTab.root] at the bottom, rendered inside [SageNavScaffold].
 *
 * - The selected tab is rendered with SAGE's tab-switch animation (`tabSwitchTransition`) and
 *   Voyager's saveable state keyed by the tab, as the sample does.
 * - A push or pop inside a tab uses Voyager's `SlideTransition`; each screen is wrapped in
 *   `WithPerScreenViewModelStore`.
 * - Switching away from a tab leaves its stack intact during the exit animation and marks it to
 *   reopen at its root on the next entry; re-tapping the selected tab pops it to its root.
 * - A [TablessScreen] on top of the active tab selects no nav item.
 * - [onRouteChanged] runs once for the initial route and once per visible route change (keyed by
 *   the tab and top screen keys, with the active-screen fallback during the registration lag);
 *   `ReExpandTopBarOnRouteChange` runs on the same key.
 * - [LocalShellNavigator] is provided to the top bar and every screen; [LocalShellTopBarScroll] is
 *   provided to [topBar].
 *
 * [homeTabKey] must be one of [tabs]. [onOuterBack] is called when Back reaches the active tab's
 * root (until the wider Back policy replaces it).
 */
@Composable
@Suppress("LongParameterList", "LongMethod")
fun SageTabShell(
    tabs: List<ShellTab>,
    widthClass: WidthClass,
    topBar: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    homeTabKey: String = tabs.first().key,
    chrome: ShellChrome = ShellChrome.Default,
    topBarCollapse: TopBarCollapse = TopBarCollapse.Always,
    snackbarHostState: SnackbarHostState? = null,
    bottomOverlay: (@Composable () -> Unit)? = null,
    onRouteChanged: (ShellRoute) -> Unit = {},
    onOuterBack: () -> Unit = {},
) {
    val homeTab = tabs.firstOrNull { it.key == homeTabKey }
        ?: error("Home tab '$homeTabKey' is not one of the shell's tabs")
    val activeTabNavigator = rememberSaveable(saver = ShellActiveTabNavigator.Saver) {
        ShellActiveTabNavigator()
    }

    TabNavigator(tab = homeTab) { tabNavigator ->
        val outerBack = rememberUpdatedState(onOuterBack)
        val navigation = remember(tabNavigator, tabs, activeTabNavigator) {
            DefaultShellNavigator(tabNavigator, tabs, activeTabNavigator)
        }
        val backHandler = remember(navigation) {
            ShellBackHandler { handleShellBack(navigation) { outerBack.value() } }
        }

        val currentTab = tabNavigator.current as ShellTab
        val activeNavigator = activeTabNavigator.navigatorFor(currentTab.key)
        val activeScreen = activeScreenFor(
            currentTabKey = currentTab.key,
            currentTabRoot = currentTab.root,
            registeredTabKey = activeTabNavigator.tabKey,
            registeredScreen = activeNavigator?.lastItem,
        )
        val route = shellRouteFor(currentTab, activeScreen)
        val routeKey = shellRouteKey(currentTab.key, activeScreen.key)
        val topBarScroll = rememberTopBarScroll()

        val reportRoute by rememberUpdatedState(onRouteChanged)
        LaunchedEffect(routeKey) { reportRoute(route) }
        ReExpandTopBarOnRouteChange(topBarScroll, routeKey)

        // An external route that switches tabs registers its inner navigator one frame later;
        // apply the pending screen once that registration lands.
        val pendingTarget = navigation.pendingTarget
        LaunchedEffect(pendingTarget, activeNavigator, currentTab.key) {
            if (pendingTarget != null && pendingTarget.tabKey == currentTab.key) {
                navigation.applyPendingTarget()
            }
        }

        CompositionLocalProvider(
            LocalShellNavigator provides navigation,
            LocalShellBackHandler provides backHandler,
            LocalShellActiveTabNavigator provides activeTabNavigator,
        ) {
            SageNavScaffold(
                navItems = tabs.map { it.navItem },
                selectedKey = selectedNavKey(currentTab.key, activeScreen),
                onSelect = { key -> navigation.selectTab(key) },
                widthClass = widthClass,
                chrome = chrome,
                topBarScroll = topBarScroll,
                topBar = {
                    CompositionLocalProvider(LocalShellTopBarScroll provides topBarScroll) {
                        topBar()
                    }
                },
                modifier = modifier,
                topBarCollapse = topBarCollapse,
                snackbarHostState = snackbarHostState,
                bottomOverlay = bottomOverlay,
            ) {
                ShellCurrentTab(tabNavigator)
            }
        }
    }
}

/**
 * The selected tab's content, animated on switch with SAGE's tab-switch transition while keeping
 * Voyager's saveable-state contract for each tab's inner stack and saved state.
 */
@Composable
private fun ShellCurrentTab(tabNavigator: TabNavigator) {
    val animationScale = LocalAnimationScale.current
    val spec = remember(animationScale) { tabSwitchSpec(animationScale) }
    val density = LocalDensity.current
    AnimatedContent(
        targetState = tabNavigator.current,
        contentKey = { it.key },
        transitionSpec = { tabSwitchTransition(spec, density) },
        label = "TabSwitch",
    ) { tab ->
        tabNavigator.saveableState("currentTab", tab) {
            tab.Content()
        }
    }
}

/**
 * The shell's navigation operations, shared by tab taps, screens and external routes.
 *
 * All of them mutate the same two navigators, so the nav chrome, a pushed screen's calls and a deep
 * target cannot drift apart.
 */
private class DefaultShellNavigator(
    private val tabNavigator: TabNavigator,
    private val tabs: List<ShellTab>,
    private val activeTabNavigator: ShellActiveTabNavigator,
) : ShellNavigator {
    /**
     * The external target waiting for its tab's inner navigator to register. Set by [navigateTo];
     * cleared by [applyPendingTarget].
     */
    var pendingTarget: ShellTarget? by mutableStateOf(null)
        private set

    private val currentTab: ShellTab
        get() = tabNavigator.current as ShellTab

    private fun tabFor(key: String): ShellTab? = tabs.firstOrNull { it.key == key }

    override fun push(screen: Screen) {
        val navigator = activeTabNavigator.navigatorFor(currentTab.key) ?: return
        if (navigator.lastItem.key != screen.key) {
            navigator.push(screen)
        }
    }

    override fun pop(): Boolean {
        val navigator = activeTabNavigator.navigatorFor(currentTab.key) ?: return false
        val canPop = navigator.canPop
        if (canPop) navigator.pop()
        return canPop
    }

    override fun selectTab(key: String) {
        val target = tabFor(key) ?: return
        val current = currentTab
        when (tabTapFor(current.key, target.key)) {
            TabTap.PopToRoot -> activeTabNavigator.navigatorFor(current.key)?.popAll()

            TabTap.SwitchTab -> {
                activeTabNavigator.resetToRootOnNextEntry(current.key)
                tabNavigator.current = target
            }
        }
    }

    override fun navigateTo(target: ShellTarget) {
        val tab = tabFor(target.tabKey) ?: return
        pendingTarget = target
        val current = currentTab
        if (current.key != tab.key) {
            activeTabNavigator.resetToRootOnNextEntry(current.key)
            tabNavigator.current = tab
            return
        }
        // Same tab: the navigator is already registered, so apply now instead of waiting for the
        // pending-target effect.
        applyPendingTarget()
    }

    /** Applies the pending target once its tab's navigator is available. */
    fun applyPendingTarget() {
        val target = pendingTarget ?: return
        val navigator = tabFor(target.tabKey)?.let { activeTabNavigator.navigatorFor(it.key) } ?: return
        navigator.popAll()
        val screen = target.screen
        if (screen != null && navigator.lastItem.key != screen.key) {
            navigator.push(screen)
        }
        pendingTarget = null
    }

    override val route: ShellRoute
        get() {
            val tab = currentTab
            val navigator = activeTabNavigator.navigatorFor(tab.key)
            val activeScreen = activeScreenFor(
                currentTabKey = tab.key,
                currentTabRoot = tab.root,
                registeredTabKey = activeTabNavigator.tabKey,
                registeredScreen = navigator?.lastItem,
            )
            return shellRouteFor(tab, activeScreen)
        }

    override val canPop: Boolean
        get() = activeTabNavigator.navigatorFor(currentTab.key)?.canPop == true
}
