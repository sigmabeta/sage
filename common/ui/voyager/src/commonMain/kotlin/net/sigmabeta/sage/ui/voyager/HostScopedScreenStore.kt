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
import cafe.adriel.voyager.core.lifecycle.ScreenDisposable
import cafe.adriel.voyager.core.lifecycle.ScreenLifecycleStore
import cafe.adriel.voyager.core.screen.Screen
import cafe.adriel.voyager.core.screen.ScreenKey
import cafe.adriel.voyager.navigator.LocalNavigator
import cafe.adriel.voyager.navigator.Navigator
import kotlin.random.Random

/**
 * What hosts a tree of screens: an Android Activity, or a test's stand-in for one.
 *
 * Its [viewModelStoreOwner] survives a configuration change and is cleared when the host finishes
 * for good, which is exactly how long a host's screen stores may live.
 */
internal interface ScreenStoreHost {
    val viewModelStoreOwner: ViewModelStoreOwner

    /** This instance's lifecycle; a recreated host brings a new one. */
    val lifecycle: Lifecycle

    /** True while this instance is being torn down only to be recreated (a rotation). */
    val isChangingConfigurations: Boolean

    /** Extras every screen view model is created with (the `Application` on Android). */
    val creationExtras: CreationExtras
}

/**
 * Gives [screen] a lifecycle, `ViewModelStore` and saved-state registry of its own, scoped to
 * [host] as well as to `screen.key`.
 *
 * Voyager keeps its per-screen owners in one process-wide map keyed by `screen.key`, so two
 * Activities alive at once that show screens with the same keys share them, and the first to be
 * destroyed clears the other's view models. Here every host has its own stores (held by a view
 * model in the host's store, so they survive rotation), and a screen's store is released when it
 * leaves *its* host's back stack or when its host finishes. See [ScreenStoreRouter] for how a
 * Voyager disposal is attributed to a host.
 */
@Composable
internal fun HostScopedScreenStore(host: ScreenStoreHost, screen: Screen, content: @Composable () -> Unit) {
    val stores = viewModel(viewModelStoreOwner = host.viewModelStoreOwner, key = HOST_STORES_KEY) {
        HostScreenStores()
    }
    // Saved with the screen's slot in its navigator, which is per host: restored across rotation
    // and process death, and dropped by the navigator when the screen leaves its stack.
    val slot = rememberSaveable { newScreenSlot() }
    val navigator = LocalNavigator.current
    val entry = remember(stores, host, screen.key, slot, navigator) {
        ScreenStoreRouter.forgetFinishedHosts()
        stores.bind(host)
        stores.entryFor(screen, slot, navigator)
    }

    DisposableEffect(entry, host) {
        val hostLifecycle = host.lifecycle
        ScreenStoreRouter.listenFor(screen)
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) entry.save(slot)
            entry.follow(hostLifecycle)
        }
        entry.show(hostLifecycle)
        hostLifecycle.addObserver(observer)
        onDispose {
            hostLifecycle.removeObserver(observer)
            entry.hide(hostLifecycle, slot)
        }
    }

    CompositionLocalProvider(
        LocalLifecycleOwner provides entry,
        LocalViewModelStoreOwner provides entry,
        LocalSavedStateRegistryOwner provides entry,
    ) {
        content()
    }
}

/**
 * Receives Voyager's "this screen left a back stack" signal and decides which hosts it is for.
 *
 * Voyager reports it through [ScreenLifecycleStore], keyed by `screen.key` alone and shared by the
 * whole process, so the signal does not say which host's navigator sent it. It is attributed so
 * that one host's disposal never releases another host's store:
 *
 * 1. Hosts being recreated for a configuration change are never the sender: Voyager skips its
 *    disposal then.
 * 2. If a host is finishing (destroyed, not recreating), the signal is its teardown: only it is
 *    released. Its composition is disposed in the same main-thread message as its destruction, so
 *    no other host can pop a screen in between.
 * 3. Otherwise, with one host, it is that host's.
 * 4. With several live hosts, only those whose navigator no longer holds the screen are released.
 *    A host that still lists it keeps its store; if that list was stale, the store is replaced when
 *    the screen is next shown in that host (see [HostScreenStores.entryFor]) or released when the
 *    host finishes.
 *
 * Main-thread confined, like composition and Voyager's navigators.
 */
internal object ScreenStoreRouter : ScreenDisposable {
    private val hosts = mutableListOf<HostScreenStores>()

    fun register(stores: HostScreenStores) {
        hosts += stores
    }

    /**
     * Drops hosts that have finished. A finished host is kept until then, so a teardown that
     * clears its store before disposing its composition is still recognised by rule 2.
     */
    fun forgetFinishedHosts() {
        hosts.removeAll { it.isFinishing }
    }

    /** Makes sure Voyager tells this router when a screen with [screen]'s key is disposed. */
    fun listenFor(screen: Screen) {
        ScreenLifecycleStore.get(screen) { ScreenStoreRouter }
    }

    override fun onDispose(screen: Screen) {
        val key = screen.key
        val candidates = hosts.filterNot { it.isRecreating }
        val finishing = candidates.filter { it.isFinishing }
        val senders = when {
            finishing.isNotEmpty() -> finishing
            candidates.size == 1 -> candidates
            else -> candidates.filter { it.hasLeftStack(key) }
        }
        senders.forEach { it.release(key) }

        // Voyager dropped this listener with the key; a host that kept the screen still needs it.
        if (hosts.any { it.holds(key) }) listenFor(screen)
    }
}

/** One host's screen stores, held in the host's own `ViewModelStore`. */
internal class HostScreenStores : ViewModel() {
    private val entries = mutableMapOf<ScreenKey, ScreenStoreEntry>()
    private var host: ScreenStoreHost? = null
    private var isCleared = false

    init {
        ScreenStoreRouter.register(this)
    }

    /** Follows the newest instance of the host, which changes on every recreation. */
    fun bind(host: ScreenStoreHost) {
        this.host = host
    }

    val isRecreating: Boolean get() = host?.isChangingConfigurations == true

    val isFinishing: Boolean
        get() = !isRecreating && (isCleared || host?.lifecycle?.currentState == Lifecycle.State.DESTROYED)

    fun holds(key: ScreenKey): Boolean = key in entries

    /** True when the navigator [key] was last shown in no longer has it in its stack. */
    fun hasLeftStack(key: ScreenKey): Boolean {
        val navigator = entries[key]?.navigator ?: return false
        return navigator.items.none { it.key == key }
    }

    /**
     * The store for [screen] in this host. A store left from an earlier stay of the screen, which
     * this host's navigator has since dropped (its [slot] is new), is released and replaced. A store
     * shown in another slot at the same time is shared, as Voyager shares one key's owner.
     */
    fun entryFor(screen: Screen, slot: SavedState, navigator: Navigator?): ScreenStoreEntry {
        val token = slot.token
        val existing = entries[screen.key]
        if (existing != null && (existing.token == token || existing.isShown)) {
            if (navigator != null) existing.navigator = navigator
            return existing
        }
        existing?.release()
        val extras = checkNotNull(host) { "bind a host before asking for a store" }.creationExtras
        return ScreenStoreEntry(token, slot, extras).also {
            it.navigator = navigator
            entries[screen.key] = it
            ScreenStoreRouter.listenFor(screen)
        }
    }

    fun release(key: ScreenKey) {
        entries.remove(key)?.release()
    }

    override fun onCleared() {
        isCleared = true
        entries.values.forEach { it.release() }
        entries.clear()
    }
}

/**
 * One screen's owner within one host: what Voyager's `AndroidScreenLifecycleOwner` provides, minus
 * the process-wide sharing. Resumed while shown and the host is resumed, created while covered,
 * destroyed (with its view models cleared, once) when released.
 */
internal class ScreenStoreEntry(
    val token: String,
    restoredState: SavedState?,
    private val baseExtras: CreationExtras,
) : LifecycleOwner,
    ViewModelStoreOwner,
    SavedStateRegistryOwner,
    HasDefaultViewModelProviderFactory {
    private val registry = LifecycleRegistry.createUnsafe(this)
    private val savedStateController = SavedStateRegistryController.create(this)
    private var shownCount = 0
    private var isReleased = false

    /** The navigator this screen was last shown in, to tell whether it is still in its stack. */
    var navigator: Navigator? = null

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
        savedStateController.performRestore(restoredState)
        registry.currentState = Lifecycle.State.CREATED
    }

    fun show(hostLifecycle: Lifecycle) {
        shownCount++
        follow(hostLifecycle)
    }

    fun hide(hostLifecycle: Lifecycle, slot: SavedState) {
        shownCount--
        save(slot)
        follow(hostLifecycle)
    }

    fun save(slot: SavedState) {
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

private const val HOST_STORES_KEY = "net.sigmabeta.sage.ui.voyager.HostScreenStores"
private const val SLOT_TOKEN_KEY = "net.sigmabeta.sage.ui.voyager.slot"

private fun newScreenSlot(): SavedState = savedState {
    putString(SLOT_TOKEN_KEY, Random.nextLong().toULong().toString(radix = 36))
}

private val SavedState.token: String
    get() = read { getStringOrNull(SLOT_TOKEN_KEY) }.orEmpty()
