package net.sigmabeta.sage.ui.voyager

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import cafe.adriel.voyager.core.model.ScreenModel
import cafe.adriel.voyager.core.model.rememberScreenModel
import cafe.adriel.voyager.core.screen.Screen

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
 * - **Other targets** hang the store off a Voyager `ScreenModel` keyed by `screen.key`. Voyager keeps
 *   screen models while the screen is in the back stack, even when another screen covers it, and
 *   disposes them when the screen is popped; disposal clears the store, so each view model gets
 *   `onCleared()` once. A composition-scoped `remember` would not do: Voyager leaves a covered
 *   screen's composition, which would clear the store and rebuild the view model on the way back.
 *
 * Within one navigator, the screen's `key` defines "the same screen": give two arguments of one
 * destination two keys, or they will share a store.
 */
@Composable
fun WithPerScreenViewModelStore(screen: Screen, content: @Composable () -> Unit) {
    val host = currentScreenStoreHost()
    when {
        host != null -> HostScopedScreenStore(host, screen, content)
        voyagerProvidesScreenStore -> content()
        else -> ScreenModelScopedStore(screen, content)
    }
}

@Composable
private fun ScreenModelScopedStore(screen: Screen, content: @Composable () -> Unit) {
    val holder = screen.rememberScreenModel { ViewModelStoreHolder() }
    val owner = remember(holder) {
        object : ViewModelStoreOwner {
            override val viewModelStore: ViewModelStore = holder.store
        }
    }
    CompositionLocalProvider(LocalViewModelStoreOwner provides owner) {
        content()
    }
}

/** Owns one screen's store; Voyager calls [onDispose] when the screen leaves the back stack. */
private class ViewModelStoreHolder : ScreenModel {
    val store = ViewModelStore()

    override fun onDispose() {
        store.clear()
    }
}
