// Navigator.key is Voyager-internal; it is what identifies a navigator that leaves composition and is
// restored as a new instance, as a tab's does.
@file:OptIn(InternalVoyagerApi::class)

package net.sigmabeta.sage.ui.voyager

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import cafe.adriel.voyager.core.annotation.InternalVoyagerApi
import cafe.adriel.voyager.core.screen.Screen
import cafe.adriel.voyager.core.screen.ScreenKey
import cafe.adriel.voyager.navigator.Navigator
import cafe.adriel.voyager.navigator.lifecycle.NavigatorDisposable
import cafe.adriel.voyager.navigator.lifecycle.NavigatorLifecycleStore

/**
 * The `ViewModelStore` of [screen] in [navigator], where no host scopes it (JVM and JS). With a
 * [scope] it is a second store for the same screen.
 */
@Composable
internal fun rememberNavigatorScreenStore(
    navigator: Navigator,
    screen: Screen,
    scope: String? = null,
): ViewModelStoreOwner {
    val key = NavigatorScreenKey(navigator.id, screen.key, scope)
    val enclosing = LocalEnclosingScreenStore.current
    val store = remember(key, enclosing) { NavigatorScreenStores.storeFor(key).also { it.enclosing = enclosing } }
    DisposableEffect(store, navigator) {
        NavigatorScreenStores.show(store, navigator)
        onDispose { NavigatorScreenStores.hide(store, navigator) }
    }
    return store
}

/**
 * Every screen store of the process, by navigator and screen.
 *
 * Voyager's own screen models are kept by `screen.key` alone, and disposing one screen disposes every
 * model whose key begins with that screen's key. Here each navigator has its own store for a screen,
 * matched by its whole key, and a store is released:
 *
 * - once its screen is no longer in its navigator's stack and has left composition. Whenever a screen
 *   shows or hides, its navigator's stores are checked, so this covers screens that were popped
 *   while covered, and a tab that was restored at its root. A navigator that does not dispose what it
 *   replaces, as Voyager's `TabNavigator`, keeps those stores instead;
 * - when Voyager disposes its navigator for good;
 * - when the store of the screen around its navigator is released. Voyager does not dispose every nested
 *   navigator: not those inside a tab navigator that is itself nested.
 *
 * Main-thread confined, like composition and Voyager's navigators.
 */
internal object NavigatorScreenStores : NavigatorDisposable {
    private val stores = mutableMapOf<NavigatorScreenKey, NavigatorScreenStore>()

    fun storeFor(key: NavigatorScreenKey): NavigatorScreenStore = stores.getOrPut(key) { NavigatorScreenStore(key) }

    fun show(store: NavigatorScreenStore, navigator: Navigator) {
        store.shownCount++
        listenFor(navigator)
        releaseLeftStack(navigator)
    }

    fun hide(store: NavigatorScreenStore, navigator: Navigator) {
        store.shownCount--
        releaseLeftStack(navigator)
    }

    override fun onDispose(navigator: Navigator) {
        val id = navigator.id
        release { it.navigator == id }
        // Voyager dropped this listener with the key, which another window's navigator may share.
        if (stores.keys.any { it.navigator.key == navigator.key }) listenFor(navigator)
    }

    private fun listenFor(navigator: Navigator) {
        NavigatorLifecycleStore.get(navigator) { NavigatorScreenStores }
    }

    private fun releaseLeftStack(navigator: Navigator) {
        // Voyager's TabNavigator replaces its hidden tabs and does not dispose them.
        if (!navigator.disposeBehavior.disposeSteps) return
        val id = navigator.id
        val stack = navigator.items.mapTo(mutableSetOf()) { it.key }
        release { it.navigator == id && it.screenKey !in stack && stores.getValue(it).shownCount == 0 }
    }

    private fun release(condition: (NavigatorScreenKey) -> Boolean) {
        stores.keys.filter(condition).forEach { key ->
            val store = stores.remove(key) ?: return@forEach
            release { stores[it]?.enclosing === store }
            store.viewModelStore.clear()
        }
    }
}

/** One screen's store in one navigator. */
internal class NavigatorScreenStore(val key: NavigatorScreenKey) : ViewModelStoreOwner {
    override val viewModelStore = ViewModelStore()

    /** How many compositions show the screen now. */
    var shownCount = 0

    /** The store of the screen that this one's navigator is on; see [LocalEnclosingScreenStore]. */
    var enclosing: ViewModelStoreOwner? = null
}

internal data class NavigatorScreenKey(
    val navigator: NavigatorId,
    val screenKey: ScreenKey,
    /** Null for the screen's own store; [SCREEN_SCOPE] for its screen-scope store. */
    val scope: String?,
)

/**
 * A navigator across its instances: its key, which is only unique among the navigators of one window,
 * and the outermost navigator above it, which is one instance for as long as the window shows it.
 */
internal data class NavigatorId(val outermost: Navigator, val key: String)

private val Navigator.id: NavigatorId
    get() = NavigatorId(outermost = generateSequence(this) { it.parent }.last(), key = key)
