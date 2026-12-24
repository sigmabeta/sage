// Navigator.key is Voyager-internal; it is what identifies a navigator across its host's
// recreation (a restored navigator is a new instance with the same key).
@file:OptIn(InternalVoyagerApi::class)

package net.sigmabeta.sage.ui.voyager

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.lifecycle.HasDefaultViewModelProviderFactory
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.SAVED_STATE_REGISTRY_OWNER_KEY
import androidx.lifecycle.SavedStateViewModelFactory
import androidx.lifecycle.VIEW_MODEL_STORE_OWNER_KEY
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.enableSavedStateHandles
import androidx.lifecycle.viewmodel.CreationExtras
import androidx.lifecycle.viewmodel.MutableCreationExtras
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.savedstate.SavedState
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.compose.LocalSavedStateRegistryOwner
import androidx.savedstate.read
import androidx.savedstate.savedState
import cafe.adriel.voyager.core.annotation.InternalVoyagerApi
import cafe.adriel.voyager.core.lifecycle.ScreenDisposable
import cafe.adriel.voyager.core.lifecycle.ScreenLifecycleStore
import cafe.adriel.voyager.core.screen.Screen
import cafe.adriel.voyager.core.screen.ScreenKey
import cafe.adriel.voyager.navigator.LocalNavigator
import cafe.adriel.voyager.navigator.Navigator
import kotlin.random.Random

/**
 * What hosts a tree of screens: an Android Activity (or Fragment view), or a test's stand-in.
 *
 * Its [viewModelStoreOwner] survives a configuration change and is cleared when the host finishes
 * for good, which is exactly how long a host's screen stores may live.
 */
internal interface ScreenStoreHost {
    val viewModelStoreOwner: ViewModelStoreOwner

    /** This instance's lifecycle; a recreated host brings a new one. */
    val lifecycle: Lifecycle

    /**
     * True while this instance is being torn down only to be recreated: a configuration change the
     * Activity does not handle in place, or another recreation.
     */
    val isChangingConfigurations: Boolean

    /** Extras every screen view model is created with (the `Application` on Android). */
    val creationExtras: CreationExtras

    /**
     * The host's own saved state, which the screens' saved state is written into whenever the host
     * saves. Null where the host saves nothing (screens then still save when hidden or stopped).
     */
    val savedStateRegistry: SavedStateRegistry?
}

/**
 * Gives [screen] a lifecycle, `ViewModelStore` and saved-state registry of its own, scoped to
 * [host] and to the screen's slot in its navigator.
 *
 * Voyager keeps its per-screen owners in one process-wide map keyed by `screen.key`, so two
 * Activities alive at once that show screens with the same keys share them, and the first to be
 * destroyed clears the other's view models. Here every host has its own stores (held by a view
 * model in the host's store, so they survive Activity recreation), and a screen's store is
 * released when it leaves *its* navigator's stack or when its host finishes. Two navigators of one
 * host that show the same key each get their own store. See [ScreenStoreRouter] for how a Voyager
 * disposal is attributed.
 */
@Composable
internal fun HostScopedScreenStore(host: ScreenStoreHost, screen: Screen, content: @Composable () -> Unit) {
    val entry = rememberHostScopedScreenStoreEntry(host, screen)
    CompositionLocalProvider(
        LocalLifecycleOwner provides entry,
        LocalViewModelStoreOwner provides entry,
        LocalSavedStateRegistryOwner provides entry,
        LocalEnclosingScreenStore provides entry,
    ) {
        content()
    }
}

/**
 * The store entry [HostScopedScreenStore] provides, for [screen] in the current navigator, held at
 * this composition position: its slot is saved here, and it counts as shown while this is composed.
 * With a [scope] it is a second store for the same screen, kept apart from the screen's own one and
 * released with it when the screen leaves the stack (see [ScreenStoreRouter]).
 */
@Composable
internal fun rememberHostScopedScreenStoreEntry(
    host: ScreenStoreHost,
    screen: Screen,
    scope: String? = null,
): ScreenStoreEntry {
    val stores = viewModel(viewModelStoreOwner = host.viewModelStoreOwner, key = HOST_STORES_KEY) {
        HostScreenStores()
    }
    // Saved with the screen's slot in its navigator, which is per host: restored across Activity
    // recreation and process death, and dropped by the navigator when the screen leaves its stack.
    val slot = rememberSaveable { newScreenSlot() }
    val navigator = LocalNavigator.current
    val enclosing = LocalEnclosingScreenStore.current
    val entry = remember(stores, host, screen.key, slot, navigator, enclosing) {
        // Bind first: a Fragment whose last view was destroyed comes back with a live one.
        stores.bind(host)
        ScreenStoreRouter.forgetFinishedHosts()
        stores.entryFor(screen, slot, navigator, scope).also { it.enclosing = enclosing }
    }

    DisposableEffect(entry, host) {
        val hostLifecycle = host.lifecycle
        ScreenStoreRouter.listenFor(screen)
        val observer = LifecycleEventObserver { _, _ -> entry.follow(hostLifecycle) }
        entry.show(hostLifecycle)
        hostLifecycle.addObserver(observer)
        onDispose {
            hostLifecycle.removeObserver(observer)
            entry.hide(hostLifecycle)
            stores.releaseIfLeft(entry)
        }
    }
    return entry
}

/**
 * Receives Voyager's "this screen left a back stack" signal and decides which stores it is for.
 *
 * Voyager reports it through [ScreenLifecycleStore], keyed by `screen.key` alone and shared by the
 * whole process, so the signal does not say which navigator sent it. It is attributed so that one
 * host's disposal never releases another host's store:
 *
 * 1. Hosts being recreated for a configuration change are never the sender: Voyager skips its
 *    disposal then.
 * 2. A finishing host (destroyed, not recreating) releases every store for the key. Its composition
 *    is disposed in the same main-thread message as its destruction.
 * 3. In live hosts, a store whose navigator no longer has the screen in its stack is the definite
 *    sender (a pop or replace). If there is one anywhere, only those are released. One that is still
 *    shown, by its exit animation, is released when it hides, unless its screen is back in the stack.
 * 4. Otherwise, unless a host is tearing down right now, live stores whose navigator is not on
 *    screen (or no longer known) are released: a navigator that left composition, or a stack an
 *    app rebuilt while it was hidden. A navigator on screen that still lists the screen keeps it.
 *
 * "Tearing down right now" means a host is finishing, or a host's store was cleared since a screen
 * store was last set up; Android clears an Activity's store in the same message that disposes its
 * composition. In that window rule 4 is skipped, so a hidden tab of a live host is never mistaken
 * for the finishing host's screen. A store skipped this way is released when its screen is next
 * shown in that navigator or when its host finishes.
 *
 * Releasing a store also releases those of the navigators nested in its screen: Voyager does not dispose
 * the ones inside a nested tab navigator.
 *
 * Main-thread confined, like composition and Voyager's navigators.
 */
internal object ScreenStoreRouter : ScreenDisposable {
    private val hosts = mutableListOf<HostScreenStores>()
    private var teardownPending = false

    fun register(stores: HostScreenStores) {
        if (hosts.none { it === stores }) hosts += stores
    }

    fun unregister(stores: HostScreenStores) {
        hosts.removeAll { it === stores }
        teardownPending = true
    }

    fun lists(stores: HostScreenStores): Boolean = hosts.any { it === stores }

    /** Drops hosts that have finished, and ends the teardown window: a new screen is being set up. */
    fun forgetFinishedHosts() {
        hosts.removeAll { it.isFinishing }
        teardownPending = false
    }

    /** Makes sure Voyager tells this router when a screen with [screen]'s key is disposed. */
    fun listenFor(screen: Screen) {
        ScreenLifecycleStore.get(screen) { ScreenStoreRouter }
    }

    override fun onDispose(screen: Screen) {
        val key = screen.key
        val candidates = hosts.filterNot { it.isRecreating }
        val finishing = candidates.filter { it.isFinishing }
        val live = candidates.filterNot { it.isFinishing }

        finishing.forEach { it.releaseAll(key) }
        val definite = live.associateWith { it.entriesThatLeftStack(key) }.filterValues { it.isNotEmpty() }
        if (definite.isNotEmpty()) {
            definite.forEach { (stores, entries) -> stores.releaseWhenHidden(entries) }
        } else if (finishing.isEmpty() && !teardownPending) {
            live.forEach { it.release(it.entriesOffScreen(key)) }
        }

        // Voyager dropped this listener with the key; a host that kept the screen still needs it.
        if (hosts.any { it.holds(key) }) listenFor(screen)
    }
}

/** One host's screen stores, held in the host's own `ViewModelStore`. */
internal class HostScreenStores : ViewModel() {
    /** By slot token: each slot of each navigator has its own store. */
    private val entries = mutableMapOf<String, ScreenStoreEntry>()

    /** The latest navigator instance for each navigator key, from this host instance only. */
    private val navigators = mutableMapOf<String, Navigator>()
    private var isCleared = false
    private val hostObserver = LifecycleEventObserver { _, event ->
        if (event == Lifecycle.Event.ON_STOP) saveAll()
    }

    /** The host instance last bound; null once cleared, so a finished Activity is not retained. */
    var host: ScreenStoreHost? = null
        private set

    /**
     * Follows the newest instance of the host, which changes on every recreation, and (re)lists
     * this host with the router.
     */
    fun bind(host: ScreenStoreHost) {
        if (isCleared) return
        ScreenStoreRouter.register(this)
        if (host === this.host) return
        detach()
        this.host = host
        // The previous instance's navigators are gone; this instance registers its own as it shows.
        navigators.clear()
        host.lifecycle.addObserver(hostObserver)
        host.savedStateRegistry?.let { registry ->
            if (registry.getSavedStateProvider(SAVE_PROVIDER_KEY) == null) {
                // Before API 28 an Activity saves before it stops, so ON_STOP alone is too late.
                registry.registerSavedStateProvider(SAVE_PROVIDER_KEY) {
                    saveAll()
                    savedState()
                }
            }
        }
    }

    val isRecreating: Boolean get() = !isCleared && host?.isChangingConfigurations == true

    val isFinishing: Boolean
        get() = isCleared || (!isRecreating && host?.lifecycle?.currentState == Lifecycle.State.DESTROYED)

    fun holds(key: ScreenKey): Boolean = entries.values.any { it.screenKey == key }

    /** Stores for [key] whose navigator no longer has it in its stack. */
    fun entriesThatLeftStack(key: ScreenKey): List<ScreenStoreEntry> =
        entries.values.filter { it.screenKey == key && hasLeftStack(it) }

    private fun hasLeftStack(entry: ScreenStoreEntry): Boolean {
        val navigator = entry.navigatorKey?.let(navigators::get)
        return navigator != null && navigator.items.none { it.key == entry.screenKey }
    }

    /** Stores for [key] whose navigator shows nothing in this host, or is not known here any more. */
    fun entriesOffScreen(key: ScreenKey): List<ScreenStoreEntry> = entries.values.filter { entry ->
        val navigatorKey = entry.navigatorKey
        entry.screenKey == key &&
            (navigatorKey == null || navigatorKey !in navigators || !isShowing(navigatorKey))
    }

    private fun isShowing(navigatorKey: String) =
        entries.values.any { it.isShown && it.navigatorKey == navigatorKey }

    /**
     * The store for [screen] in this [slot]. A store left from an earlier stay of the screen in the
     * same navigator, which the navigator has since dropped (the slot is new), is released.
     */
    fun entryFor(
        screen: Screen,
        slot: SavedState,
        navigator: Navigator?,
        scope: String? = null,
    ): ScreenStoreEntry {
        val token = slot.token
        if (navigator != null) navigators[navigator.key] = navigator
        val existing = entries[token]
        if (existing != null && existing.screenKey == screen.key) {
            existing.slot = slot
            if (navigator != null) existing.navigatorKey = navigator.key
            return existing
        }
        // Only the same kind of store is stale: a screen's own store and its screen-scope store are
        // set up in the same composition, before either is marked shown.
        release(
            entries.values.filter {
                it.screenKey == screen.key && it.scope == scope && !it.isShown &&
                    it.navigatorKey == navigator?.key
            },
        )
        val extras = checkNotNull(host) { "bind a host before asking for a store" }.creationExtras
        return ScreenStoreEntry(screen.key, token, slot, extras, scope).also {
            it.navigatorKey = navigator?.key
            entries[token] = it
            ScreenStoreRouter.listenFor(screen)
        }
    }

    fun releaseAll(key: ScreenKey) = release(entries.values.filter { it.screenKey == key })

    /** Releases [left] now, or once hidden: a screen may be pushed again while its exit still animates. */
    fun releaseWhenHidden(left: Collection<ScreenStoreEntry>) {
        val (shown, hidden) = left.partition { it.isShown }
        shown.forEach { it.releaseOnHide = true }
        release(hidden)
    }

    /** Called when [entry] hides: does the release [releaseWhenHidden] put off, if it still applies. */
    fun releaseIfLeft(entry: ScreenStoreEntry) {
        if (entry.isShown || !entry.releaseOnHide) return
        entry.releaseOnHide = false
        if (hasLeftStack(entry)) release(listOf(entry))
    }

    fun release(toRelease: Collection<ScreenStoreEntry>) {
        toRelease.toList().forEach { entry ->
            entries.remove(entry.token)
            release(entries.values.filter { it.enclosing === entry })
            entry.release()
        }
    }

    private fun saveAll() {
        entries.values.forEach { it.save() }
    }

    private fun detach() {
        val previous = host ?: return
        previous.lifecycle.removeObserver(hostObserver)
        previous.savedStateRegistry?.unregisterSavedStateProvider(SAVE_PROVIDER_KEY)
    }

    override fun onCleared() {
        isCleared = true
        entries.values.forEach { it.release() }
        entries.clear()
        navigators.clear()
        detach()
        host = null
        ScreenStoreRouter.unregister(this)
    }
}

/**
 * One screen's owner within one host: what Voyager's `AndroidScreenLifecycleOwner` provides, minus
 * the process-wide sharing. Resumed while shown and the host is resumed, created while covered,
 * destroyed (with its view models cleared, once) when released.
 */
internal class ScreenStoreEntry(
    val screenKey: ScreenKey,
    val token: String,
    /** The slot's saved state, written whenever the screen hides or the host stops or saves. */
    var slot: SavedState,
    private val baseExtras: CreationExtras,
    /** Null for the screen's own store; [SCREEN_SCOPE] for its screen-scope store. */
    val scope: String? = null,
) : LifecycleOwner,
    ViewModelStoreOwner,
    SavedStateRegistryOwner,
    HasDefaultViewModelProviderFactory {
    private val registry = LifecycleRegistry.createUnsafe(this)
    private val savedStateController = SavedStateRegistryController.create(this)
    private var shownCount = 0
    private var isReleased = false

    /** The key of the navigator this screen was last shown in. */
    var navigatorKey: String? = null

    /** The store of the screen that [navigatorKey]'s navigator is on; see [LocalEnclosingScreenStore]. */
    var enclosing: ViewModelStoreOwner? = null

    /** Set when this screen left the stack while it was still shown. */
    var releaseOnHide = false

    override val lifecycle: Lifecycle get() = registry

    override val viewModelStore: ViewModelStore = ViewModelStore()

    override val savedStateRegistry: SavedStateRegistry get() = savedStateController.savedStateRegistry

    override val defaultViewModelProviderFactory: ViewModelProvider.Factory = SavedStateViewModelFactory()

    override val defaultViewModelCreationExtras: CreationExtras
        get() = MutableCreationExtras(baseExtras).apply {
            set(SAVED_STATE_REGISTRY_OWNER_KEY, this@ScreenStoreEntry)
            set(VIEW_MODEL_STORE_OWNER_KEY, this@ScreenStoreEntry)
        }

    val isShown: Boolean get() = shownCount > 0

    init {
        savedStateController.performAttach()
        enableSavedStateHandles()
        savedStateController.performRestore(slot)
        registry.currentState = Lifecycle.State.CREATED
    }

    fun show(hostLifecycle: Lifecycle) {
        shownCount++
        follow(hostLifecycle)
    }

    fun hide(hostLifecycle: Lifecycle) {
        shownCount--
        save()
        follow(hostLifecycle)
    }

    fun save() {
        if (!isReleased) savedStateController.performSave(slot)
    }

    /**
     * Mirrors the host's state, capped at created while covered. A destroyed host counts as created:
     * a recreating host's screens carry on, and a finishing host releases them explicitly.
     */
    fun follow(hostLifecycle: Lifecycle) {
        if (isReleased) return
        val hostState = maxOf(hostLifecycle.currentState, Lifecycle.State.CREATED)
        val cap = if (isShown) Lifecycle.State.RESUMED else Lifecycle.State.CREATED
        registry.currentState = minOf(hostState, cap)
    }

    fun release() {
        if (isReleased) return
        isReleased = true
        viewModelStore.clear()
        registry.currentState = Lifecycle.State.DESTROYED
    }
}

internal const val HOST_STORES_KEY = "net.sigmabeta.sage.ui.voyager.HostScreenStores"
private const val SAVE_PROVIDER_KEY = "net.sigmabeta.sage.ui.voyager.screens"
private const val SLOT_TOKEN_KEY = "net.sigmabeta.sage.ui.voyager.slot"

private fun newScreenSlot(): SavedState = savedState {
    putString(SLOT_TOKEN_KEY, Random.nextLong().toULong().toString(radix = 36))
}

private val SavedState.token: String
    get() = read { getStringOrNull(SLOT_TOKEN_KEY) }.orEmpty()
