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
import cafe.adriel.voyager.navigator.lifecycle.NavigatorDisposable
import cafe.adriel.voyager.navigator.lifecycle.NavigatorLifecycleStore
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
        navigator?.let(ScreenStoreRouter::listenFor)
        val observer = LifecycleEventObserver { _, _ -> entry.follow(hostLifecycle) }
        entry.show(hostLifecycle)
        stores.onShown(entry)
        hostLifecycle.addObserver(observer)
        onDispose {
            hostLifecycle.removeObserver(observer)
            entry.hide(hostLifecycle)
            stores.onHidden(entry)
        }
    }
    return entry
}

/**
 * Receives Voyager's disposal signals and decides which stores they are for.
 *
 * Most stores need no signal: whenever a screen shows or hides, its host releases the stores of that
 * screen's navigator whose screens have left the stack (see [HostScreenStores.releaseLeftStack]). The
 * signals cover the rest.
 *
 * A **navigator** that goes for good ([NavigatorLifecycleStore]) releases its own stores, matched by the
 * navigator instance, in the one host that has it, and by its key in a finishing host, which has let go
 * of its navigators.
 *
 * A **screen** that left a back stack ([ScreenLifecycleStore]) is reported by `screen.key` alone, for the
 * whole process, so the signal does not say which navigator sent it. Only stores that can be shown to
 * be meant are released:
 *
 * 1. Hosts being recreated for a configuration change are never the sender: Voyager skips its
 *    disposal then.
 * 2. A finishing host (destroyed, not recreating) releases every store for the key.
 * 3. In live hosts, a store is released when its navigator no longer has the screen in its stack. One
 *    that is still shown, by its exit animation, is released when it hides, unless its screen is back
 *    in the stack.
 *
 * Any other store for the key is another navigator's copy and is left alone.
 *
 * Releasing a store also releases those of the navigators nested in its screen: Voyager does not dispose
 * the ones inside a nested tab navigator.
 *
 * Main-thread confined, like composition and Voyager's navigators.
 */
internal object ScreenStoreRouter : ScreenDisposable, NavigatorDisposable {
    private val hosts = mutableListOf<HostScreenStores>()

    fun register(stores: HostScreenStores) {
        if (hosts.none { it === stores }) hosts += stores
    }

    fun unregister(stores: HostScreenStores) {
        hosts.removeAll { it === stores }
    }

    fun lists(stores: HostScreenStores): Boolean = hosts.any { it === stores }

    /** Drops hosts that have finished: a new screen is being set up. */
    fun forgetFinishedHosts() {
        hosts.removeAll { it.isFinishing }
    }

    /** Makes sure Voyager tells this router when a screen with [screen]'s key is disposed. */
    fun listenFor(screen: Screen) {
        ScreenLifecycleStore.get(screen) { ScreenStoreRouter }
    }

    /** Makes sure Voyager tells this router when a navigator with [navigator]'s key is disposed. */
    fun listenFor(navigator: Navigator) {
        NavigatorLifecycleStore.get(navigator) { ScreenStoreRouter }
    }

    override fun onDispose(screen: Screen) {
        val key = screen.key
        val (finishing, live) = hosts.filterNot { it.isRecreating }.partition { it.isFinishing }
        finishing.forEach { it.releaseAll(key) }
        live.forEach { it.releaseWhenHidden(it.entriesThatLeftStack(key)) }

        // Voyager dropped this listener with the key; a host that kept the screen still needs it.
        if (hosts.any { it.holds(key) }) listenFor(screen)
    }

    override fun onDispose(navigator: Navigator) {
        hosts.filterNot { it.isRecreating }.forEach { it.releaseNavigator(navigator) }

        // As above: another host's navigator may have the same key.
        if (hosts.any { it.holdsNavigator(navigator.key) }) listenFor(navigator)
    }
}

/** One host's screen stores, held in the host's own `ViewModelStore`. */
internal class HostScreenStores : ViewModel() {
    /** By slot token: each slot of each navigator has its own store. */
    private val entries = mutableMapOf<String, ScreenStoreEntry>()

    private var isCleared = false

    /** Set while [host] is null because its instance was destroyed: whether another is to follow. */
    private var destroyedToRecreate: Boolean? = null
    private val hostObserver = LifecycleEventObserver { _, event ->
        when (event) {
            Lifecycle.Event.ON_STOP -> saveAll()
            Lifecycle.Event.ON_DESTROY -> letGoOfHost()
            else -> Unit
        }
    }

    /** The host instance last bound; null once it is destroyed, so that it is not retained. */
    var host: ScreenStoreHost? = null
        private set

    /**
     * Follows the newest instance of the host, which changes on every recreation, and (re)lists
     * this host with the router.
     */
    fun bind(host: ScreenStoreHost) {
        if (isCleared) return
        ScreenStoreRouter.register(this)
        // Each screen looks its host up for itself, so one instance arrives here as many objects.
        if (host.lifecycle === this.host?.lifecycle) return
        // The previous instance's navigators are gone; this instance registers its own as it shows.
        letGoOfHost()
        destroyedToRecreate = null
        this.host = host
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

    val isRecreating: Boolean
        get() = !isCleared && (destroyedToRecreate ?: (host?.isChangingConfigurations == true))

    val isFinishing: Boolean
        get() = isCleared || (!isRecreating && (destroyedToRecreate != null || isHostDestroyed()))

    private fun isHostDestroyed() = host?.lifecycle?.currentState == Lifecycle.State.DESTROYED

    fun holds(key: ScreenKey): Boolean = entries.values.any { it.screenKey == key }

    /** Stores for [key] whose navigator no longer has it in its stack. */
    fun entriesThatLeftStack(key: ScreenKey): List<ScreenStoreEntry> =
        entries.values.filter { it.screenKey == key && hasLeftStack(it) }

    private fun hasLeftStack(entry: ScreenStoreEntry): Boolean =
        entry.navigator?.hasInStack(entry.screenKey) == false

    /** True while this host refers to [navigator] itself, which refers to the composition it came from. */
    fun holdsNavigator(navigator: Navigator): Boolean = entries.values.any { it.navigator === navigator }

    fun holdsNavigator(key: String): Boolean = entries.values.any { it.navigatorKey == key }

    fun onShown(entry: ScreenStoreEntry) {
        if (entry.navigator?.hasInStack(entry.screenKey) == true) entry.wasInStack = true
        releaseLeftStack(entry.navigator)
    }

    fun onHidden(entry: ScreenStoreEntry) {
        if (entry.navigator?.hasInStack(entry.screenKey) == true) entry.releaseOnHide = false
        releaseLeftStack(entry.navigator)
    }

    /**
     * Releases every hidden store of the navigator whose screen has left its stack, whether or not Voyager
     * reported it: a tab restored at its root disposes screens before its new navigator is known here,
     * and nothing is reported while the host is being recreated.
     *
     * A screen that was never in the stack, drawn beside it, is not the navigator's to drop. Nor is one
     * that left a navigator which does not dispose what it replaces, as Voyager's `TabNavigator`.
     */
    private fun releaseLeftStack(navigator: Navigator?) {
        if (navigator == null) return
        val dropsScreens = navigator.disposeBehavior.disposeSteps
        release(
            entries.values.filter {
                it.navigator === navigator && !it.isShown && hasLeftStack(it) &&
                    (it.releaseOnHide || (dropsScreens && it.wasInStack))
            },
        )
    }

    /** Releases every store of [navigator]. A finishing host no longer knows the instance, only its key. */
    fun releaseNavigator(navigator: Navigator) = release(
        entries.values.filter { it.navigator === navigator || (isFinishing && it.navigatorKey == navigator.key) },
    )

    /**
     * Hands [navigator] the stores of the instance it continues: the one [previous] store was in, or one
     * with its key that shows nothing now, as a tab's or a destroyed host's. An instance that still
     * shows a screen is another navigator that happens to have the same key, in another `ComposeView` say.
     */
    private fun continueIn(navigator: Navigator, previous: ScreenStoreEntry?) {
        val showing = entries.values.filter { it.isShown }.mapNotNull { it.navigator }
        entries.values
            .filter { it.navigatorKey == navigator.key && it.navigator !== navigator }
            .filter { entry -> entry.navigator === previous?.navigator || showing.none { it === entry.navigator } }
            .forEach { it.navigator = navigator }
    }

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
        val existing = entries[token]?.takeIf { it.screenKey == screen.key }
        if (navigator != null) continueIn(navigator, previous = existing)
        if (existing != null) {
            existing.slot = slot
            if (navigator != null) existing.moveTo(navigator)
            return existing
        }
        // Only the same kind of store is stale: a screen's own store and its screen-scope store are
        // set up in the same composition, before either is marked shown.
        release(
            entries.values.filter {
                it.screenKey == screen.key && it.scope == scope && !it.isShown &&
                    it.navigatorKey == navigator?.key && it.navigator === navigator
            },
        )
        val extras = checkNotNull(host) { "bind a host before asking for a store" }.creationExtras
        return ScreenStoreEntry(screen.key, token, slot, extras, scope).also {
            navigator?.let(it::moveTo)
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

    /** Forgets the destroyed instance and its navigators, but not how it ended: Voyager's signals follow. */
    private fun letGoOfHost() {
        destroyedToRecreate = isRecreating
        entries.values.forEach { it.navigator = null }
        detach()
        host = null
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
        private set

    /** That navigator's instance; null after its host was destroyed, until the next one restores it. */
    var navigator: Navigator? = null

    fun moveTo(navigator: Navigator) {
        navigatorKey = navigator.key
        this.navigator = navigator
    }

    /** The store of the screen that [navigatorKey]'s navigator is on; see [LocalEnclosingScreenStore]. */
    var enclosing: ViewModelStoreOwner? = null

    /** Set once this screen was shown while in its navigator's stack. */
    var wasInStack = false

    /** Set when Voyager disposed this screen while it was still shown. */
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
private fun Navigator.hasInStack(key: ScreenKey): Boolean = items.any { it.key == key }

private const val SAVE_PROVIDER_KEY = "net.sigmabeta.sage.ui.voyager.screens"
private const val SLOT_TOKEN_KEY = "net.sigmabeta.sage.ui.voyager.slot"

private fun newScreenSlot(): SavedState = savedState {
    putString(SLOT_TOKEN_KEY, Random.nextLong().toULong().toString(radix = 36))
}

private val SavedState.token: String
    get() = read { getStringOrNull(SLOT_TOKEN_KEY) }.orEmpty()
