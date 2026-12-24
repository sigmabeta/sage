package net.sigmabeta.sage.ui.voyager

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import cafe.adriel.voyager.core.model.ScreenModel
import cafe.adriel.voyager.core.model.rememberScreenModel
import cafe.adriel.voyager.core.screen.Screen
import cafe.adriel.voyager.navigator.LocalNavigator

/**
 * Whether Voyager already gives every screen its own `ViewModelStoreOwner` on this target. It does
 * on Android (through its `AndroidScreenLifecycleOwner`) and does not anywhere else. Only consulted
 * when [currentScreenStoreHost] finds no host.
 */
internal expect val voyagerProvidesScreenStore: Boolean

/**
 * The host the current composition belongs to (the Activity on Android), or null where screens are
 * not hosted that way (desktop, web, or an Android composition with no view-tree owners).
 */
@Composable
internal expect fun currentScreenStoreHost(): ScreenStoreHost?

/**
 * Makes the host to use instead of [currentScreenStoreHost]: tests run the Android store on the desktop
 * with it. Called once per screen, as each screen looks up a host object of its own on Android.
 */
internal val LocalScreenStoreHost = staticCompositionLocalOf<(() -> ScreenStoreHost)?> { null }

@Composable
private fun screenStoreHost(): ScreenStoreHost? {
    val testHost = LocalScreenStoreHost.current ?: return currentScreenStoreHost()
    return remember(testHost) { testHost() }
}

/**
 * Gives each Voyager [screen] its own [ViewModelStore], so a `viewModel()` call inside [content]
 * resolves one instance per screen rather than one per window.
 *
 * - **Android** scopes the store to the hosting Activity as well as to `screen.key`. Voyager's own
 *   per-screen owner lives in a process-wide map keyed by `screen.key` alone, so when an Activity is
 *   relaunched in the same process, the finishing one would clear the new one's view models on its
 *   way out. Here each Activity keeps its own stores (in its own `ViewModelStore`, so they survive
 *   Activity recreation); a store is cleared when its screen leaves that Activity's back stack or
 *   when that Activity finishes for good. [content] also gets this screen's `LocalLifecycleOwner`
 *   and `LocalSavedStateRegistryOwner`, with saved state restored after process death.
 * - **Other targets** keep the store by navigator and `screen.key` while the screen is in that
 *   navigator's back stack, even when another screen covers it. It is cleared when the popped screen
 *   has left composition or its navigator goes for good, so each view model gets `onCleared()`
 *   once. The same screen in two navigators (two tabs, two windows) has a store in each. Outside any
 *   navigator the store hangs off a Voyager `ScreenModel`, which nothing disposes.
 *
 * A store is also cleared with the store of the screen around it, when the navigator is nested in one.
 *
 * Within one navigator, the screen's `key` defines "the same screen": give two arguments of one
 * destination two keys, or they will share a store.
 */
@Composable
fun WithPerScreenViewModelStore(screen: Screen, content: @Composable () -> Unit) {
    val host = screenStoreHost()
    when {
        host != null -> HostScopedScreenStore(host, screen, content)

        voyagerProvidesScreenStore -> content()

        else -> {
            val owner = hostlessStoreOwner(screen)
            CompositionLocalProvider(
                LocalViewModelStoreOwner provides owner,
                LocalEnclosingScreenStore provides owner,
                content = content,
            )
        }
    }
}

/**
 * A [ViewModelStoreOwner] that lives exactly as long as [screen] stays in the current navigator's
 * stack, for view models that several screens of that navigator share: typically a stack's root,
 * whose state a screen pushed above it reads and updates.
 *
 * It is a second store for [screen], separate from the one [WithPerScreenViewModelStore] gives it,
 * so a plain `viewModel()` in any screen keeps its per-screen meaning; code that wants the shared
 * instance asks for it with `viewModel(viewModelStoreOwner = owner)` (or provides [owner] as
 * `LocalViewModelStoreOwner` around the lookup).
 *
 * Call it inside the navigator whose stack holds [screen], at a position that stays composed while
 * any screen that uses it is shown: above the navigator's per-screen content, not inside [screen]'s
 * own content, which leaves composition while another screen covers it. The store is cleared once,
 * when [screen] is popped or its navigator leaves for good, on the same rules as the per-screen
 * store: per host and navigator slot on Android, per navigator on JVM and JS.
 */
@Composable
fun rememberScreenScopeViewModelStoreOwner(screen: Screen): ViewModelStoreOwner {
    val host = screenStoreHost()
    if (host != null) return rememberHostScopedScreenStoreEntry(host, screen, SCREEN_SCOPE)
    return hostlessStoreOwner(screen, SCREEN_SCOPE)
}

/**
 * The store of the screen around the current composition, or null outside any. Stores made inside it, for
 * the screens of a nested navigator, are released with it.
 *
 * Not `LocalViewModelStoreOwner`, which Voyager and apps also provide.
 */
internal val LocalEnclosingScreenStore = staticCompositionLocalOf<ViewModelStoreOwner?> { null }

/** Tells a screen's screen-scope store apart from its own store. */
internal const val SCREEN_SCOPE = "net.sigmabeta.sage.ui.voyager.screen-scope"

@Composable
private fun hostlessStoreOwner(screen: Screen, scope: String? = null): ViewModelStoreOwner {
    val navigator = LocalNavigator.current
    if (navigator != null) return rememberNavigatorScreenStore(navigator, screen, scope)
    return screen.rememberScreenModel(tag = scope) { ViewModelStoreHolder() }.owner
}

/** Owns the store of a screen outside any navigator; Voyager calls [onDispose] if it disposes the screen. */
private class ViewModelStoreHolder : ScreenModel {
    val store = ViewModelStore()

    val owner: ViewModelStoreOwner = object : ViewModelStoreOwner {
        override val viewModelStore: ViewModelStore = store
    }

    override fun onDispose() {
        store.clear()
    }
}
