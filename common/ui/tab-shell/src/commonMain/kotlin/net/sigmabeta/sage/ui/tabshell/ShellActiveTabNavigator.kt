package net.sigmabeta.sage.ui.tabshell

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.staticCompositionLocalOf
import cafe.adriel.voyager.core.annotation.ExperimentalVoyagerApi
import cafe.adriel.voyager.core.annotation.InternalVoyagerApi
import cafe.adriel.voyager.core.screen.Screen
import cafe.adriel.voyager.navigator.LocalNavigatorSaver
import cafe.adriel.voyager.navigator.Navigator
import cafe.adriel.voyager.navigator.NavigatorSaver
import cafe.adriel.voyager.navigator.defaultNavigatorSaver
import cafe.adriel.voyager.navigator.lifecycle.NavigatorLifecycleStore
import net.sigmabeta.sage.ui.navscaffold.ShellScreenArea
import net.sigmabeta.sage.ui.voyager.WithPerScreenViewModelStore
import net.sigmabeta.sage.ui.voyager.rememberScreenScopeViewModelStoreOwner

/**
 * Holds each composed tab's inner [Navigator], keyed by tab, so the shell can drive a tab's stack
 * from outside that tab's composition.
 *
 * A tab registers when its content enters composition and unregisters when it leaves, so during a
 * switch both the outgoing and the incoming tab are registered. A tab revived during its own exit
 * animation (A → B → A inside the switch) never left composition, so it is still registered. The
 * registration is a composition side effect: a tab composed for the first time has no navigator
 * until the frame after the switch, and [navigatorFor] returns null meanwhile.
 */
@Stable
internal class ShellActiveTabNavigator(
    rootResets: Set<String> = emptySet(),
) {
    private val navigators = mutableStateMapOf<String, Navigator>()

    /** Each tab's last navigator, also while the tab is hidden, so a removed tab can be released. */
    private val lastNavigators = mutableMapOf<String, Navigator>()

    /** Tabs left through a switch; each reopens at its root when it is next composed. */
    private val rootResetsOnEntry = rootResets.toMutableSet()

    /** Registers [navigator] as [tabKey]'s stack. */
    fun register(tabKey: String, navigator: Navigator) {
        navigators[tabKey] = navigator
        lastNavigators[tabKey] = navigator
    }

    /** Removes [tabKey]'s registration only if [navigator] is still the one registered for it. */
    fun unregister(tabKey: String, navigator: Navigator) {
        if (navigators[tabKey] === navigator) {
            navigators.remove(tabKey)
        }
    }

    /**
     * Marks [tabKey] to reopen at its root the next time it is composed.
     *
     * The shell calls this when a switch leaves the tab instead of popping it on the spot, so the
     * exit animation shows the screen that was visible.
     */
    fun resetToRootOnNextEntry(tabKey: String) {
        rootResetsOnEntry += tabKey
    }

    /** True while [tabKey] is waiting to reopen at its root. */
    fun rootResetPending(tabKey: String): Boolean = tabKey in rootResetsOnEntry

    /** Clears [tabKey]'s pending reset after the tab has been composed with it applied. */
    fun clearRootReset(tabKey: String) {
        rootResetsOnEntry -= tabKey
    }

    /** The navigator registered for [tabKey], or null before that tab's first composition lands. */
    fun navigatorFor(tabKey: String): Navigator? = navigators[tabKey]

    /** The tabs that are composed now. */
    val composedTabs: Set<String> get() = navigators.keys.toSet()

    /**
     * Releases every tab that was shown before, is not composed and is not among [keptTabs]: its
     * screens' view models, its pending reset and, through [removeState], its saved state.
     *
     * Voyager never does this for a tab: a tab navigator does not dispose the navigators inside it. The
     * tab's navigator is reported as gone, not its screens: Voyager identifies a screen by its key
     * alone, and another tab or window may show the same one.
     */
    fun releaseTabsExcept(keptTabs: Set<String>, removeState: (tabKey: String) -> Unit) {
        // A tab hidden since before the host was recreated has no navigator here, but has a reset.
        val left = (lastNavigators.keys + rootResetsOnEntry) - keptTabs - navigators.keys
        left.forEach { tabKey ->
            lastNavigators.remove(tabKey)?.let(NavigatorLifecycleStore::remove)
            rootResetsOnEntry -= tabKey
            removeState(tabKey)
        }
    }

    companion object {
        /**
         * Saves the tabs waiting to reopen at their root, so a process restore or other recreation
         * keeps the same policy. The navigator registration is rebuilt by composition and is not
         * saved.
         */
        val Saver: Saver<ShellActiveTabNavigator, List<String>> = Saver(
            save = { it.rootResetsOnEntry.toList() },
            restore = { ShellActiveTabNavigator(rootResets = it.toSet()) },
        )
    }
}

/** Provided by [SageTabShell] around the tab navigator; there is no sensible default. */
internal val LocalShellActiveTabNavigator = staticCompositionLocalOf<ShellActiveTabNavigator> {
    error("No ShellActiveTabNavigator provided — render tabs inside SageTabShell.")
}

/**
 * Voyager's default navigator saver, shared so its identity is stable across recompositions.
 *
 * The shell overrides [LocalNavigatorSaver] with its own savers for the outer tab navigator and
 * each tab's inner [Navigator]; inside their content it restores this default, so a nested
 * Navigator in a screen, the top bar or the bottom overlay saves and restores its own stack
 * instead of using a tab-key lookup or the tab re-entry reset.
 */
@OptIn(ExperimentalVoyagerApi::class)
internal val DefaultNavigatorSaver: NavigatorSaver<Any> = defaultNavigatorSaver()

/**
 * Hosts one tab's inner back stack. Registering its navigator under the tab's key lets the shell
 * drive the tab from outside this tab's composition. A tab composed for the first time registers
 * one frame after it is selected, so the shell goes through [activeScreenFor].
 *
 * A tab left through a switch reopens at its root (see [shellTabNavigatorSaver]) without the stack
 * being popped while the switch animates: the exit animation keeps showing the screen the user was
 * on, and the reset is applied when the tab is composed again.
 */
@OptIn(ExperimentalVoyagerApi::class)
@Composable
internal fun ShellTabContent(tab: ShellTab) {
    val activeTabNavigator = LocalShellActiveTabNavigator.current
    val navigation = LocalShellNavigator.current
    val routeReports = LocalShellRouteReports.current
    val screenStates = rememberTabScreenStates()
    val tabSaver = remember(tab, activeTabNavigator) {
        shellTabNavigatorSaver(activeTabNavigator, tab.key)
    }
    // Clear the reset only after this composition succeeded: if it is retried, the saver has
    // already restored the tab at its root and the mark must still be there for the retry.
    val resetOnEntry = remember(tab, activeTabNavigator) {
        activeTabNavigator.rootResetPending(tab.key)
    }
    if (resetOnEntry) {
        SideEffect { activeTabNavigator.clearRootReset(tab.key) }
    }

    CompositionLocalProvider(LocalNavigatorSaver provides tabSaver) {
        Navigator(
            screen = tab.root,
            onBackPressed = {
                navigation.back()
                false
            },
        ) { navigator ->
            DisposableEffect(tab.key, navigator) {
                activeTabNavigator.register(tab.key, navigator)
                onDispose { activeTabNavigator.unregister(tab.key, navigator) }
            }
            DisposableEffect(tab.key, navigator, navigator.items, routeReports) {
                routeReports.retainStack(tab.key, navigator.items.mapTo(mutableSetOf()) { it.key })
                onDispose {}
            }
            // Held here, above the per-screen content, so it stays composed whichever screen is on
            // top; scoped to the root, which never leaves the tab's stack.
            val tabStoreOwner = rememberScreenScopeViewModelStoreOwner(tab.root)
            // The tab's own Navigator above is created under tabSaver; screens' nested Navigators
            // get Voyager's default saver instead.
            CompositionLocalProvider(
                LocalNavigatorSaver provides DefaultNavigatorSaver,
                LocalShellTabViewModelStoreOwner provides tabStoreOwner,
            ) {
                ShellScreenTransition(
                    tabKey = tab.key,
                    navigator = navigator,
                    screenStates = screenStates,
                    widthClass = LocalShellWidthClass.current,
                ) { screen, isPaneSwap, isLeaving ->
                    WithPerScreenViewModelStore(screen) {
                        val requestKey = ShellRequestKey(tab.key, screen.key)
                        val chrome = LocalShellChrome.current
                            .chromeFor(requestKey, screen, LocalShellDefaultChrome.current)
                        CompositionLocalProvider(
                            LocalShellRequestKey provides requestKey,
                            LocalShellNavigator provides rememberScreenNavigator(navigation, requestKey),
                        ) {
                            val isLeft = isLeaving || tab.key != LocalShellActiveTabKey.current
                            ShellScreenArea(chrome, isPaneSwap, isLeft) { screen.Content() }
                        }
                    }
                }
            }
        }
    }
}

/**
 * Restores a tab's stack, except when the tab was left through a switch: then it reopens at its
 * root (see [ShellActiveTabNavigator.resetToRootOnNextEntry]).
 *
 * The switch itself never pops the outgoing tab, so its exit animation keeps showing the screen
 * the user was on. Applying the reset here, as the tab is composed again, means the pop is never
 * visible; the screens leaving the stack are released the way a pop would release them. Their saved
 * state in this tab goes with [TabScreenStates.removeLeftStack] once the tab is composed.
 */
@OptIn(ExperimentalVoyagerApi::class, InternalVoyagerApi::class)
internal fun shellTabNavigatorSaver(
    activeTabNavigator: ShellActiveTabNavigator,
    tabKey: String,
): NavigatorSaver<Any> =
    NavigatorSaver { initialScreens, key, stateHolder, disposeBehavior, parent ->
        listSaver(
            save = { navigator -> navigator.items },
            restore = { items ->
                if (activeTabNavigator.rootResetPending(tabKey)) {
                    val navigator = Navigator(initialScreens, key, stateHolder, disposeBehavior, parent)
                    val kept = initialScreens.mapTo(mutableSetOf()) { it.key }
                    items.filterNot { it.key in kept }.forEach { screen ->
                        navigator.dispose(screen)
                        // This navigator is new and has not seen the keys Voyager saved the screen
                        // under, so its dispose leaves them in Voyager's holder.
                        voyagerScreenStateKeys(tabKey, screen.key).forEach(stateHolder::removeState)
                    }
                    navigator
                } else {
                    Navigator(items, key, stateHolder, disposeBehavior, parent)
                }
            },
        )
    }

/**
 * Saves the outer tab navigator as its tab keys rather than its [ShellTab] screens: a [ShellTab]
 * carries its nav item's composable lambdas, which cannot be saved into Android's state Bundle.
 *
 * Restoring resolves each key against the current tabs and keeps the saved order; keys with no
 * matching current tab are dropped, and if none match it falls back to [initialScreens].
 */
@OptIn(ExperimentalVoyagerApi::class, InternalVoyagerApi::class)
internal fun shellTabKeysNavigatorSaver(
    currentTabs: State<List<ShellTab>>,
): NavigatorSaver<Any> =
    NavigatorSaver { initialScreens, key, stateHolder, disposeBehavior, parent ->
        listSaver(
            save = { navigator -> navigator.items.map { it.key } },
            restore = { keys ->
                val restored = keys.mapNotNull { tabKey ->
                    currentTabs.value.firstOrNull { it.key == tabKey }
                }
                val items: List<Screen> =
                    if (restored.isEmpty()) initialScreens else restored
                Navigator(items, key, stateHolder, disposeBehavior, parent)
            },
        )
    }
