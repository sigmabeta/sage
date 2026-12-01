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
 * on Android (through its `AndroidScreenLifecycleOwner`) and does not anywhere else.
 */
internal expect val voyagerProvidesScreenStore: Boolean

/**
 * Gives each Voyager [screen] its own [ViewModelStore], so a `viewModel()` call inside [content]
 * resolves one instance per screen rather than one per window.
 *
 * Voyager's per-screen owner exists only on Android. Elsewhere every screen would share the
 * ancestor's store, so pushing one argument of a destination, popping it and pushing another would
 * show the first one's content, because the cached view model is reused.
 *
 * - Android is a passthrough: Voyager's owner already survives for as long as the screen stays in
 *   the back stack, and wrapping again would replace it and lose its saved-state restoration.
 * - Other targets hang the store off a Voyager `ScreenModel` keyed by `screen.key`. Voyager keeps
 *   screen models while the screen is in the back stack, even when another screen covers it, and
 *   disposes them when the screen is popped; disposal clears the store, so each view model gets
 *   `onCleared()` once. A composition-scoped `remember` would not do: Voyager leaves a covered
 *   screen's composition, which would clear the store and rebuild the view model on the way back.
 *
 * The screen's `key` therefore defines "the same screen": give two arguments of one destination
 * two keys, or they will share a store.
 */
@Composable
fun WithPerScreenViewModelStore(screen: Screen, content: @Composable () -> Unit) {
    if (voyagerProvidesScreenStore) {
        content()
        return
    }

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
