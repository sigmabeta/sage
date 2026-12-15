package net.sigmabeta.sage.ui.tabshell

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import cafe.adriel.voyager.core.annotation.ExperimentalVoyagerApi
import cafe.adriel.voyager.core.annotation.InternalVoyagerApi
import cafe.adriel.voyager.navigator.LocalNavigatorSaver
import cafe.adriel.voyager.navigator.Navigator
import cafe.adriel.voyager.navigator.NavigatorSaver
import cafe.adriel.voyager.transitions.SlideTransition
import net.sigmabeta.sage.ui.voyager.WithPerScreenViewModelStore

/**
 * Holds the active tab's inner [Navigator] so the shell can pop a tab's pushed screens from outside
 * that tab's composition.
 *
 * [tabKey] names the tab that registered [navigator]. The registration is a composition side
 * effect, so it can still point at the outgoing tab for one frame after a switch; anything that
 * acts on the current tab goes through [navigatorFor] rather than reading [navigator] directly.
 */
@Stable
internal class ShellActiveTabNavigator(
    rootResets: Set<String> = emptySet(),
) {
    var tabKey: String? by mutableStateOf(null)
        private set

    var navigator: Navigator? by mutableStateOf(null)
        private set

    /** Tabs left through a switch; each reopens at its root when it is next composed. */
    private val rootResetsOnEntry = rootResets.toMutableSet()

    /** Registers [navigator] as [tabKey]'s stack, replacing any previous registration. */
    fun register(tabKey: String, navigator: Navigator) {
        this.tabKey = tabKey
        this.navigator = navigator
    }

    /** Clears the registration only if [navigator] is still the registered one. */
    fun unregister(navigator: Navigator) {
        if (this.navigator === navigator) {
            this.navigator = null
            this.tabKey = null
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

    /** The navigator registered for [tabKey], or null while another (outgoing) tab owns it. */
    fun navigatorFor(tabKey: String): Navigator? = navigator.takeIf { this.tabKey == tabKey }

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

/** One Back request, shared by the shell's affordances and platform Back. */
internal fun interface ShellBackHandler {
    fun back()
}

/** Provided by [SageTabShell] around the tabs; there is no sensible default. */
internal val LocalShellBackHandler = staticCompositionLocalOf<ShellBackHandler> {
    error("No ShellBackHandler provided — render tabs inside SageTabShell.")
}

/**
 * Back from the active tab: pops it if it can, otherwise hands Back to the host via [onOuterBack].
 * The wider shell Back policy swaps this one function later.
 */
internal fun handleShellBack(navigator: ShellNavigator, onOuterBack: () -> Unit) {
    if (!navigator.pop()) onOuterBack()
}

/**
 * Hosts one tab's inner back stack. Registering [navigator] together with its tab lets the shell
 * pop the active tab from outside this tab's composition. The registration can lag the selected
 * tab by one frame while tabs swap, so the shell goes through [activeScreenFor].
 *
 * A tab left through a switch reopens at its root (see [shellTabNavigatorSaver]) without the stack
 * being popped while the switch animates: the exit animation keeps showing the screen the user was
 * on, and the reset is applied when the tab is composed again.
 */
@OptIn(ExperimentalVoyagerApi::class)
@Composable
internal fun ShellTabContent(tab: ShellTab) {
    val activeTabNavigator = LocalShellActiveTabNavigator.current
    val backHandler = LocalShellBackHandler.current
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
                backHandler.back()
                false
            },
        ) { navigator ->
            DisposableEffect(tab.key, navigator) {
                activeTabNavigator.register(tab.key, navigator)
                onDispose { activeTabNavigator.unregister(navigator) }
            }
            SlideTransition(navigator) { screen ->
                WithPerScreenViewModelStore(screen) {
                    CompositionLocalProvider(LocalShellScreenKey provides screen.key) {
                        screen.Content()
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
 * visible; the screens leaving the stack are released the way a pop would release them.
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
                    items.filterNot { it.key in kept }.forEach(navigator::dispose)
                    navigator
                } else {
                    Navigator(items, key, stateHolder, disposeBehavior, parent)
                }
            },
        )
    }
