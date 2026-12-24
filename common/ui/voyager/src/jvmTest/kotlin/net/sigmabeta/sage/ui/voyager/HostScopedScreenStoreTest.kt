package net.sigmabeta.sage.ui.voyager

import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.LocalSaveableStateRegistry
import androidx.compose.runtime.saveable.SaveableStateRegistry
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.viewmodel.CreationExtras
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.savedstate.SavedState
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.compose.LocalSavedStateRegistryOwner
import androidx.savedstate.read
import androidx.savedstate.savedState
import cafe.adriel.voyager.core.annotation.InternalVoyagerApi
import cafe.adriel.voyager.core.screen.Screen
import cafe.adriel.voyager.core.screen.ScreenKey
import cafe.adriel.voyager.navigator.CurrentScreen
import cafe.adriel.voyager.navigator.Navigator
import cafe.adriel.voyager.navigator.NavigatorDisposeBehavior
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.test.assertNotSame
import kotlin.test.assertSame

/**
 * Drives [HostScopedScreenStore] with stand-in hosts, so the Android scoping (one Activity's
 * teardown must not clear another's screens) runs on the desktop host with the real Voyager
 * navigator. Desktop Voyager disposes a navigator's screens whenever it leaves composition, which
 * is what an Activity being destroyed for good does on Android.
 */
@Suppress("LargeClass") // One set of stand-in hosts and navigators serves every case.
@OptIn(ExperimentalTestApi::class, InternalVoyagerApi::class)
class HostScopedScreenStoreTest {
    private class TrackedViewModel : ViewModel() {
        var clearedCount = 0
            private set

        override fun onCleared() {
            clearedCount++
        }
    }

    private class StoreOwner : ViewModelStoreOwner {
        override val viewModelStore = ViewModelStore()
    }

    /** Every store a test created; cleared afterwards so no host outlives its test in the router. */
    private val storeOwners = mutableListOf<StoreOwner>()

    @AfterTest
    fun clearHosts() {
        storeOwners.forEach { it.viewModelStore.clear() }
    }

    /** One Activity instance: a recreated Activity is a new [FakeHost] sharing the [storeOwner]. */
    private inner class FakeHost(
        val name: String,
        val storeOwner: StoreOwner = StoreOwner(),
    ) : ScreenStoreHost,
        LifecycleOwner,
        SavedStateRegistryOwner {
        private val registry = LifecycleRegistry.createUnsafe(this)
        private val savedStateController = SavedStateRegistryController.create(this)

        init {
            storeOwners += storeOwner
            savedStateController.performAttach()
            savedStateController.performRestore(null)
            registry.currentState = Lifecycle.State.RESUMED
        }

        override val viewModelStoreOwner: ViewModelStoreOwner get() = storeOwner
        override val lifecycle: Lifecycle get() = registry
        override var isChangingConfigurations = false
        override val creationExtras: CreationExtras = CreationExtras.Empty
        override val savedStateRegistry: SavedStateRegistry get() = savedStateController.savedStateRegistry

        fun moveTo(state: Lifecycle.State) {
            registry.currentState = state
        }

        /** What the Activity's `onSaveInstanceState` does. */
        fun saveInstanceState(): SavedState = savedState().also { savedStateController.performSave(it) }
    }

    private val localHost = staticCompositionLocalOf<FakeHost> { error("no host") }

    /** How [Log] names what a screen saw: the host's name, or a navigator within it. */
    private val localLabel = staticCompositionLocalOf { "" }

    /** What each host's screens saw, by host name then screen argument. */
    private class Log {
        val viewModels = mutableMapOf<String, MutableList<TrackedViewModel>>()
        val lifecycles = mutableMapOf<String, Lifecycle>()

        fun record(host: String, argument: String, viewModel: TrackedViewModel, lifecycle: Lifecycle) {
            viewModels.getOrPut("$host/$argument") { mutableListOf() }.add(viewModel)
            lifecycles["$host/$argument"] = lifecycle
        }

        fun single(host: String, argument: String) = viewModels.getValue("$host/$argument").distinct().single()

        fun latest(host: String, argument: String) = viewModels.getValue("$host/$argument").last()

        fun lifecycle(host: String, argument: String) = lifecycles.getValue("$host/$argument")
    }

    /**
     * A destination shared by every host, as an app's `data object` screens are: same instance,
     * same key in every Activity.
     */
    private inner class Destination(private val argument: String, private val log: Log) : Screen {
        override val key: ScreenKey = "destination-$argument"

        @Composable
        override fun Content() {
            val activity = localHost.current
            // Every screen looks its Activity up for itself, and gets an object of its own for it.
            val host = remember(activity) { object : ScreenStoreHost by activity {} }
            HostScopedScreenStore(host, this) {
                val viewModel = viewModel { TrackedViewModel() }
                log.record(localLabel.current, argument, viewModel, LocalLifecycleOwner.current.lifecycle)
            }
        }
    }

    @Composable
    private fun Host(
        host: FakeHost,
        root: Screen,
        // The same navigator key in every host, as two instances of one Activity would have.
        navigatorKey: String = "shell",
        label: String = host.name,
        onNavigator: (Navigator) -> Unit,
    ) {
        CompositionLocalProvider(localHost provides host, localLabel provides label) {
            Navigator(root, key = navigatorKey) {
                onNavigator(it)
                CurrentScreen()
            }
        }
    }

    private fun `a finishing host leaves the other host's stores alone`(storeClearedFirst: Boolean) =
        runComposeUiTest {
            val log = Log()
            val a = Destination("a", log)
            val b = Destination("b", log)
            val old = FakeHost("old")
            val new = FakeHost("new")
            var oldShown by mutableStateOf(true)
            var tick by mutableStateOf(0)
            lateinit var oldNavigator: Navigator
            lateinit var newNavigator: Navigator
            setContent {
                Column {
                    if (oldShown) Host(old, a) { oldNavigator = it }
                    @Suppress("UNUSED_EXPRESSION")
                    tick
                    Host(new, a) { newNavigator = it }
                }
            }
            runOnIdle {
                oldNavigator.push(b)
                newNavigator.push(b)
            }
            waitForIdle()
            val newB = log.single("new", "b")
            val oldA = log.single("old", "a")
            val oldB = log.single("old", "b")

            // The old Activity is destroyed for good while the new one is showing the same keys.
            runOnIdle {
                old.moveTo(Lifecycle.State.DESTROYED)
                if (storeClearedFirst) old.storeOwner.viewModelStore.clear()
                oldShown = false
            }
            waitForIdle()
            runOnIdle { if (!storeClearedFirst) old.storeOwner.viewModelStore.clear() }
            tick++
            waitForIdle()

            assertEquals(1, oldA.clearedCount, "the finishing host's covered screen is cleared once")
            assertEquals(1, oldB.clearedCount, "the finishing host's shown screen is cleared once")
            assertEquals(0, newB.clearedCount, "the other host's view model survives")
            assertSame(newB, log.latest("new", "b"), "and is still the one its screen resolves")
            assertEquals(Lifecycle.State.RESUMED, log.lifecycle("new", "b").currentState)

            // The surviving host's own pop still clears its store, and only that screen's.
            runOnIdle { newNavigator.pop() }
            waitForIdle()
            assertEquals(1, newB.clearedCount, "popping clears the surviving host's store")
            assertEquals(Lifecycle.State.DESTROYED, log.lifecycle("new", "b").currentState)
            val newA = log.single("new", "a")
            assertEquals(0, newA.clearedCount)

            runOnIdle { newNavigator.push(b) }
            waitForIdle()
            assertNotSame(newB, log.latest("new", "b"), "a re-push builds a fresh view model")
        }

    @Test
    fun `a host destroyed for good does not clear another host's screens with the same keys`() =
        `a finishing host leaves the other host's stores alone`(storeClearedFirst = false)

    @Test
    fun `the same holds when the finishing host's store is cleared before its composition goes`() =
        `a finishing host leaves the other host's stores alone`(storeClearedFirst = true)

    @Test
    fun `with two live hosts a pop in one clears only that host's store`() = runComposeUiTest {
        val log = Log()
        val a = Destination("a", log)
        val b = Destination("b", log)
        val first = FakeHost("first")
        val second = FakeHost("second")
        lateinit var firstNavigator: Navigator
        lateinit var secondNavigator: Navigator
        setContent {
            Column {
                Host(first, a) { firstNavigator = it }
                Host(second, a) { secondNavigator = it }
            }
        }
        runOnIdle {
            firstNavigator.push(b)
            secondNavigator.push(b)
        }
        waitForIdle()

        runOnIdle { firstNavigator.pop() }
        waitForIdle()

        assertEquals(1, log.single("first", "b").clearedCount)
        assertEquals(0, log.single("second", "b").clearedCount)
        assertEquals(0, log.single("first", "a").clearedCount)
    }

    @Test
    fun `a recreated host keeps every screen's store and a later pop still clears it`() = runComposeUiTest {
        val log = Log()
        val a = Destination("a", log)
        val b = Destination("b", log)
        val before = FakeHost("host")
        val after = FakeHost("host", before.storeOwner)
        var current by mutableStateOf(before)
        var shown by mutableStateOf(true)
        // What the Activity saves for its next instance. (Compose's StateRestorationTester has no
        // desktop implementation, so this plays its part.)
        var saved: Map<String, List<Any?>>? = null
        lateinit var registry: SaveableStateRegistry
        lateinit var navigator: Navigator
        setContent {
            if (shown) {
                registry = remember { SaveableStateRegistry(saved) { true } }
                CompositionLocalProvider(LocalSaveableStateRegistry provides registry) {
                    Host(current, a) { navigator = it }
                }
            }
        }
        runOnIdle { navigator.push(b) }
        waitForIdle()
        val firstA = log.single("host", "a")
        val firstB = log.single("host", "b")

        // A host recreation: this instance goes, a new one with the same store composes the saved stack.
        runOnIdle {
            // Copied, because the navigator's state holder hands out its live map, and desktop
            // Voyager empties it when the navigator leaves composition (Android skips that on a
            // configuration change).
            saved = registry.performSave().deepCopy()
            before.isChangingConfigurations = true
            before.moveTo(Lifecycle.State.DESTROYED)
            shown = false
        }
        waitForIdle()
        runOnIdle {
            current = after
            shown = true
        }
        waitForIdle()

        assertSame(firstB, log.latest("host", "b"), "the shown screen keeps its view model")
        assertEquals(0, firstB.clearedCount)
        assertEquals(Lifecycle.State.RESUMED, log.lifecycle("host", "b").currentState)

        runOnIdle { navigator.pop() }
        waitForIdle()
        assertEquals(1, firstB.clearedCount, "a pop after the recreation clears the popped screen")
        assertSame(firstA, log.latest("host", "a"), "the covered screen kept its view model too")
        assertEquals(0, firstA.clearedCount)
    }

    @Test
    fun `a covered screen keeps its store, is created while covered, and a pop clears it once`() =
        runComposeUiTest {
            val log = Log()
            val a = Destination("a", log)
            val b = Destination("b", log)
            val host = FakeHost("host")
            lateinit var navigator: Navigator
            setContent { Host(host, a) { navigator = it } }
            waitForIdle()
            assertEquals(Lifecycle.State.RESUMED, log.lifecycle("host", "a").currentState)

            runOnIdle { navigator.push(b) }
            waitForIdle()
            assertEquals(Lifecycle.State.CREATED, log.lifecycle("host", "a").currentState)
            runOnIdle { host.moveTo(Lifecycle.State.STARTED) }
            assertEquals(Lifecycle.State.STARTED, log.lifecycle("host", "b").currentState)
            runOnIdle { host.moveTo(Lifecycle.State.RESUMED) }

            val popped = log.single("host", "b")
            runOnIdle { navigator.pop() }
            waitForIdle()
            assertEquals(1, popped.clearedCount)
            assertEquals(0, log.single("host", "a").clearedCount, "the revealed screen kept its view model")
            assertEquals(Lifecycle.State.RESUMED, log.lifecycle("host", "a").currentState)

            runOnIdle { host.storeOwner.viewModelStore.clear() }
            assertEquals(1, log.single("host", "a").clearedCount, "the host finishing clears what is left")
            assertEquals(1, popped.clearedCount, "and nothing twice")
        }

    /** The host's screen stores, as the wrapper finds them. */
    private fun storesOf(host: FakeHost): HostScreenStores = ViewModelProvider.create(
        host.storeOwner.viewModelStore,
        viewModelFactory { initializer { HostScreenStores() } },
    )[HOST_STORES_KEY, HostScreenStores::class]

    @Test
    fun `a cleared host leaves the router and lets go of its host, even mid-recreation`() = runComposeUiTest {
        val log = Log()
        val host = FakeHost("host")
        var shown by mutableStateOf(true)
        setContent { if (shown) Host(host, Destination("a", log)) {} }
        waitForIdle()
        val stores = runOnIdle { storesOf(host) }
        assertTrue(ScreenStoreRouter.lists(stores))

        // Recreation starts, then the Activity finishes instead: no new instance ever binds.
        runOnIdle {
            host.isChangingConfigurations = true
            host.moveTo(Lifecycle.State.DESTROYED)
            shown = false
        }
        waitForIdle()
        runOnIdle { host.storeOwner.viewModelStore.clear() }

        assertFalse(ScreenStoreRouter.lists(stores), "a cleared host is dropped at once")
        assertNull(stores.host, "and no longer holds the destroyed host instance")
        assertFalse(stores.isRecreating)
        assertTrue(stores.isFinishing)
        assertEquals(1, log.single("host", "a").clearedCount)
    }

    @Test
    fun `a live host's pop is released while another host is still finishing`() = runComposeUiTest {
        val log = Log()
        val a = Destination("a", log)
        val b = Destination("b", log)
        val old = FakeHost("old")
        val new = FakeHost("new")
        var oldShown by mutableStateOf(true)
        lateinit var oldNavigator: Navigator
        lateinit var newNavigator: Navigator
        setContent {
            Column {
                if (oldShown) Host(old, a) { oldNavigator = it }
                Host(new, a) { newNavigator = it }
            }
        }
        runOnIdle {
            oldNavigator.push(b)
            newNavigator.push(b)
        }
        waitForIdle()

        // The old host is destroyed but its composition has not gone yet, and the live host drops
        // a screen from its stack before anything recomposes (as an app's navigator saver does).
        runOnIdle {
            old.moveTo(Lifecycle.State.DESTROYED)
            newNavigator.pop()
            newNavigator.dispose(b)
            assertEquals(1, log.single("old", "b").clearedCount, "the finishing host releases its own")
        }
        // The live host's screen is still shown at that point, so its store goes when it hides.
        waitForIdle()
        assertEquals(1, log.single("new", "b").clearedCount, "the live host's pop is not swallowed")

        runOnIdle { oldShown = false }
        waitForIdle()
        runOnIdle { old.storeOwner.viewModelStore.clear() }
        assertEquals(1, log.single("old", "b").clearedCount, "nothing is cleared twice")
        assertEquals(0, log.single("new", "a").clearedCount)
    }

    @Test
    fun `after a host recreation a covered screen is judged against the new navigator`() = runComposeUiTest {
        val log = Log()
        val a = Destination("a", log)
        val b = Destination("b", log)
        val c = Destination("c", log)
        val before = FakeHost("rotating")
        val after = FakeHost("rotating", before.storeOwner)
        val bystander = FakeHost("bystander")
        var current by mutableStateOf(before)
        var shown by mutableStateOf(true)
        var saved: Map<String, List<Any?>>? = null
        lateinit var registry: SaveableStateRegistry
        lateinit var navigator: Navigator
        setContent {
            Column {
                if (shown) {
                    registry = remember { SaveableStateRegistry(saved) { true } }
                    CompositionLocalProvider(LocalSaveableStateRegistry provides registry) {
                        Host(current, a) { navigator = it }
                    }
                }
                // Another live host, so the recreating host's own stack has to decide.
                Host(bystander, a) {}
            }
        }
        runOnIdle { navigator.push(b) }
        waitForIdle()
        runOnIdle { navigator.push(c) }
        waitForIdle()
        val coveredB = log.single("rotating", "b")

        runOnIdle {
            saved = registry.performSave().deepCopy()
            before.isChangingConfigurations = true
            before.moveTo(Lifecycle.State.DESTROYED)
            shown = false
        }
        waitForIdle()
        runOnIdle {
            current = after
            shown = true
        }
        waitForIdle()
        assertSame(coveredB, log.latest("rotating", "b"))
        assertEquals(listOf(a, b, c).map { it.key }, navigator.items.map { it.key }, "the stack was restored")

        // Disposed while `c` is still on screen, so only the stack can say `b` is gone.
        runOnIdle {
            navigator.popUntilRoot()
            navigator.dispose(b)
            assertEquals(1, coveredB.clearedCount, "the covered screen left the new instance's stack")
        }
        waitForIdle()
        assertEquals(1, log.single("rotating", "c").clearedCount)
        assertEquals(0, log.single("rotating", "a").clearedCount)
    }

    @Test
    fun `a host whose view was destroyed while its store lives on is listed again when it returns`() =
        runComposeUiTest {
            val log = Log()
            val a = Destination("a", log)
            val b = Destination("b", log)
            // A Fragment: its view (and view lifecycle) goes, its store stays.
            val firstView = FakeHost("fragment")
            val secondView = FakeHost("fragment", firstView.storeOwner)
            var current by mutableStateOf<FakeHost?>(firstView)
            lateinit var navigator: Navigator
            setContent { current?.let { Host(it, a) { navigator = it } } }
            waitForIdle()
            runOnIdle {
                firstView.moveTo(Lifecycle.State.DESTROYED)
                current = null
            }
            waitForIdle()
            runOnIdle { current = secondView }
            waitForIdle()
            assertTrue(ScreenStoreRouter.lists(runOnIdle { storesOf(secondView) }))

            runOnIdle { navigator.push(b) }
            waitForIdle()
            runOnIdle { navigator.pop() }
            waitForIdle()
            assertEquals(1, log.single("fragment", "b").clearedCount, "its pops are released again")
        }

    @Test
    fun `one key in two navigators of one host gets a store in each`() = runComposeUiTest {
        val log = Log()
        val host = FakeHost("host")
        val a = Destination("a", log)
        val c = Destination("c", log)
        val d = Destination("d", log)
        lateinit var left: Navigator
        lateinit var right: Navigator
        setContent {
            Column {
                Host(host, a, navigatorKey = "left", label = "left") { left = it }
                Host(host, a, navigatorKey = "right", label = "right") { right = it }
            }
        }
        runOnIdle { right.push(c) }
        waitForIdle()
        runOnIdle { right.push(d) }
        waitForIdle()
        val rightC = log.single("right", "c")

        // The same key shown in the other navigator while the first one has it covered.
        runOnIdle { left.push(c) }
        waitForIdle()
        val leftC = log.single("left", "c")
        assertNotSame(rightC, leftC)
        assertEquals(0, rightC.clearedCount, "showing it elsewhere does not clear the covered one")

        runOnIdle { right.pop() }
        waitForIdle()
        assertSame(rightC, log.latest("right", "c"))

        runOnIdle { left.pop() }
        waitForIdle()
        assertEquals(1, leftC.clearedCount)
        assertEquals(0, rightC.clearedCount, "a pop in one navigator leaves the other's store")
    }

    /** Saves a counter through the screen's saved-state registry, as a `SavedStateHandle` would. */
    private inner class Counting(private val argument: String, private val counters: MutableMap<String, Int>) : Screen {
        override val key: ScreenKey = "counting-$argument"

        @Composable
        override fun Content() {
            HostScopedScreenStore(localHost.current, this) {
                val registry = LocalSavedStateRegistryOwner.current.savedStateRegistry
                DisposableEffect(registry) {
                    registry.consumeRestoredStateForKey(COUNTER)?.let { restored ->
                        counters["restored-$argument"] = restored.read { getInt(COUNTER) }
                    }
                    if (registry.getSavedStateProvider(COUNTER) == null) {
                        registry.registerSavedStateProvider(COUNTER) {
                            savedState { putInt(COUNTER, counters.getValue(argument)) }
                        }
                    }
                    onDispose { }
                }
            }
        }
    }

    private fun `a covered screen's state is saved when the host saves`(viaStop: Boolean) = runComposeUiTest {
        val counters = mutableMapOf("a" to 1, "b" to 1)
        val a = Counting("a", counters)
        val b = Counting("b", counters)
        var current by mutableStateOf(FakeHost("before"))
        var shown by mutableStateOf(true)
        var saved: Map<String, List<Any?>>? = null
        lateinit var registry: SaveableStateRegistry
        lateinit var navigator: Navigator
        setContent {
            if (shown) {
                registry = remember { SaveableStateRegistry(saved) { true } }
                CompositionLocalProvider(LocalSaveableStateRegistry provides registry) {
                    Host(current, a) { navigator = it }
                }
            }
        }
        runOnIdle { navigator.push(b) }
        waitForIdle()

        // `a` is covered (saved with 1 when it hid); its state changes while it is covered.
        counters["a"] = 2
        runOnIdle {
            // Before API 28 the Activity saves first and stops later; from 28 it stops first.
            if (viaStop) current.moveTo(Lifecycle.State.CREATED) else current.saveInstanceState()
            saved = registry.performSave().deepCopy()
        }

        // Process death: a new host with a new store, restored from what was saved.
        runOnIdle {
            current.moveTo(Lifecycle.State.DESTROYED)
            shown = false
        }
        waitForIdle()
        runOnIdle {
            current = FakeHost("after")
            shown = true
        }
        waitForIdle()
        runOnIdle { navigator.pop() }
        waitForIdle()
        assertEquals(2, counters["restored-a"], "the covered screen's latest state was saved")
    }

    @Test
    fun `a root's screen-scope store is shared by pushed screens and released with the root`() =
        runComposeUiTest {
            val log = Log()
            val a = Destination("a", log)
            val b = Destination("b", log)
            val host = FakeHost("host")
            var shown by mutableStateOf(true)
            lateinit var navigator: Navigator
            val scoped = mutableListOf<TrackedViewModel>()
            setContent {
                if (shown) {
                    CompositionLocalProvider(localHost provides host, localLabel provides host.name) {
                        Navigator(a, key = "shell") {
                            navigator = it
                            // Set up in the same composition as the root's own store, above it, and
                            // read again whichever screen is on top.
                            val owner = rememberHostScopedScreenStoreEntry(host, a, SCREEN_SCOPE)
                            check(it.lastItem.key.isNotEmpty())
                            scoped += viewModel(viewModelStoreOwner = owner) { TrackedViewModel() }
                            CurrentScreen()
                        }
                    }
                }
            }
            waitForIdle()
            val shared = scoped.last()
            runOnIdle { navigator.push(b) }
            waitForIdle()
            runOnIdle { navigator.pop() }
            waitForIdle()

            assertSame(shared, scoped.distinct().single(), "one shared instance across push and pop")
            assertEquals(0, shared.clearedCount)
            assertNotSame(shared, log.single("host", "a"), "kept apart from the root's own store")

            // Leaving for good disposes the root, which releases both of its stores.
            runOnIdle { shown = false }
            waitForIdle()
            assertEquals(1, shared.clearedCount)
            assertEquals(1, log.single("host", "a").clearedCount)
        }

    @Test
    fun `a covered screen's state is saved when the host stops`() =
        `a covered screen's state is saved when the host saves`(viaStop = true)

    @Test
    fun `a covered screen's state is saved when the host saves before stopping`() =
        `a covered screen's state is saved when the host saves`(viaStop = false)

    /** A host whose navigator shows a popped screen until [finishExit], as an exit animation does. */
    private inner class ExitingHost(val host: FakeHost, private val label: String, private val root: Screen) {
        lateinit var navigator: Navigator
        private var exiting by mutableStateOf<Screen?>(null)

        fun popKeepingShown() {
            exiting = navigator.lastItem
            navigator.pop()
        }

        fun finishExit() {
            exiting = null
        }

        @Composable
        fun Content() {
            CompositionLocalProvider(localHost provides host, localLabel provides label) {
                Navigator(root, key = label) {
                    navigator = it
                    val states = rememberSaveableStateHolder()
                    listOfNotNull(exiting, it.lastItem).distinctBy(Screen::key).forEach { screen ->
                        key(screen.key) { states.SaveableStateProvider(screen.key) { screen.Content() } }
                    }
                }
            }
        }
    }

    @Test
    fun `a screen pushed again while its pop still animates keeps its store`() = runComposeUiTest {
        val log = Log()
        val b = Destination("b", log)
        val shell = ExitingHost(FakeHost("host"), "main", Destination("a", log))
        setContent { shell.Content() }
        waitForIdle()
        runOnIdle { shell.navigator.push(b) }
        waitForIdle()
        val viewModel = log.single("main", "b")

        runOnIdle { shell.popKeepingShown() }
        waitForIdle()
        runOnIdle { shell.navigator.push(b) }
        waitForIdle()
        runOnIdle { shell.finishExit() }
        waitForIdle()
        assertEquals(0, viewModel.clearedCount, "it is still shown, and in the stack again")
        assertEquals(Lifecycle.State.RESUMED, log.lifecycle("main", "b").currentState)

        runOnIdle { shell.navigator.push(Destination("c", log)) }
        waitForIdle()
        assertEquals(0, viewModel.clearedCount, "covered, not popped")
        runOnIdle { shell.navigator.pop() }
        waitForIdle()
        assertSame(viewModel, log.single("main", "b"))

        runOnIdle { shell.navigator.pop() }
        waitForIdle()
        assertEquals(1, viewModel.clearedCount, "a real pop still clears it")
    }

    @Test
    fun `a popped screen's store is cleared when its exit ends, and another navigator's copy is not`() =
        runComposeUiTest {
            val log = Log()
            val host = FakeHost("host")
            val b = Destination("b", log)
            val left = ExitingHost(host, "left", Destination("a", log))
            val right = ExitingHost(host, "right", Destination("a", log))
            var rightShown by mutableStateOf(true)
            setContent {
                Column {
                    left.Content()
                    if (rightShown) right.Content()
                }
            }
            waitForIdle()
            runOnIdle { listOf(left, right).forEach { it.navigator.push(b) } }
            waitForIdle()

            runOnIdle { left.popKeepingShown() }
            waitForIdle()
            assertEquals(0, log.single("right", "b").clearedCount)
            runOnIdle { left.finishExit() }
            waitForIdle()
            assertEquals(1, log.single("left", "b").clearedCount)
            assertEquals(0, log.single("right", "b").clearedCount)
        }

    @Test
    fun `popping a screen releases the stores of navigators inside it that Voyager does not dispose`() =
        runComposeUiTest {
            val log = Log()
            val host = FakeHost("host")
            lateinit var outer: Navigator
            // As in a tab shell: the tab navigator does not dispose its tabs' own navigators.
            val shell = object : Screen {
                override val key: ScreenKey = "shell"

                @Composable
                override fun Content() = HostScopedScreenStore(host, this) {
                    Navigator(
                        screens = listOf(TabsScreen),
                        disposeBehavior = NavigatorDisposeBehavior(disposeNestedNavigators = false),
                    ) {
                        Navigator(Destination("inner", log)) { it.lastItem.Content() }
                    }
                }
            }
            setContent {
                CompositionLocalProvider(localHost provides host, localLabel provides "host") {
                    Navigator(Destination("a", log)) {
                        outer = it
                        it.lastItem.Content()
                    }
                }
            }
            runOnIdle { outer.push(shell) }
            waitForIdle()
            runOnIdle { outer.push(Destination("cover", log)) }
            waitForIdle()
            assertEquals(0, log.single("host", "inner").clearedCount)

            runOnIdle { outer.popUntilRoot() }
            waitForIdle()
            assertEquals(1, log.single("host", "inner").clearedCount)
        }

    /** Shows one of [shells] as a tab: hiding it leaves its navigator, and its stores, alone. */
    @Composable
    private fun Tabs(shells: List<ExitingHost>) {
        Navigator(
            screens = listOf(TabsScreen),
            disposeBehavior = NavigatorDisposeBehavior(disposeNestedNavigators = false),
        ) {
            shells.forEach { key(it) { it.Content() } }
        }
    }

    @Test
    fun `a tab reset during another tab's pop releases only what it dropped`() = runComposeUiTest {
        val log = Log()
        val host = FakeHost("host")
        val shared = Destination("shared", log)
        val left = ExitingHost(host, "left", Destination("a", log))
        val right = ExitingHost(host, "right", Destination("b", log))
        var shown by mutableStateOf(listOf(left))
        setContent { Tabs(shown) }
        waitForIdle()
        runOnIdle { left.navigator.push(shared) }
        waitForIdle()
        runOnIdle { shown = listOf(right) }
        waitForIdle()
        runOnIdle { right.navigator.push(shared) }
        waitForIdle()
        runOnIdle { right.popKeepingShown() }
        waitForIdle()
        assertEquals(0, log.single("left", "shared").clearedCount, "still in the hidden tab's stack")

        // The left tab comes back at its root: a new navigator with the same key, whose saver disposes
        // the screens above the root before it is composed. The right tab's copy still slides out.
        val reset = ExitingHost(host, "left", Destination("a", log))
        runOnIdle {
            left.navigator.dispose(shared)
            shown = listOf(right, reset)
        }
        waitForIdle()
        assertEquals(1, log.single("left", "shared").clearedCount, "the reset tab's copy")
        assertEquals(0, log.single("right", "shared").clearedCount, "still shown")

        runOnIdle { right.finishExit() }
        waitForIdle()
        assertEquals(1, log.single("left", "shared").clearedCount)
        assertEquals(1, log.single("right", "shared").clearedCount)
        assertEquals(0, log.single("right", "b").clearedCount)
    }

    @Test
    fun `a screen popped just before the host is recreated is released`() = runComposeUiTest {
        val log = Log()
        val a = Destination("a", log)
        val b = Destination("b", log)
        val before = FakeHost("host")
        val after = FakeHost("host", before.storeOwner)
        var current by mutableStateOf(before)
        var shown by mutableStateOf(true)
        var saved: Map<String, List<Any?>>? = null
        lateinit var registry: SaveableStateRegistry
        lateinit var navigator: Navigator
        setContent {
            if (shown) {
                registry = remember { SaveableStateRegistry(saved) { true } }
                CompositionLocalProvider(LocalSaveableStateRegistry provides registry) {
                    Host(current, a) { navigator = it }
                }
            }
        }
        runOnIdle { navigator.push(b) }
        waitForIdle()

        // All before the next recomposition, so nothing sees the pop until the host is recreating.
        runOnIdle {
            navigator.pop()
            saved = registry.performSave().deepCopy()
            before.isChangingConfigurations = true
            before.moveTo(Lifecycle.State.DESTROYED)
            shown = false
        }
        waitForIdle()
        runOnIdle {
            current = after
            shown = true
        }
        waitForIdle()
        assertEquals(listOf(a.key), navigator.items.map { it.key })
        assertEquals(1, log.single("host", "b").clearedCount, "the popped screen")
        assertEquals(0, log.single("host", "a").clearedCount, "the root carries on")
    }

    @Test
    fun `a destroyed host instance is let go of before the next one shows anything`() = runComposeUiTest {
        val log = Log()
        val a = Destination("a", log)
        val b = Destination("b", log)
        val before = FakeHost("host")
        val after = FakeHost("host", before.storeOwner)
        var current by mutableStateOf<FakeHost?>(before)
        lateinit var navigator: Navigator
        setContent { current?.let { Host(it, a) { shown -> navigator = shown } } }
        runOnIdle { navigator.push(b) }
        waitForIdle()
        val stores = runOnIdle { storesOf(before) }
        val old = navigator
        assertTrue(stores.holdsNavigator(old))

        runOnIdle {
            before.isChangingConfigurations = true
            before.moveTo(Lifecycle.State.DESTROYED)
            // The composition is still there, and Voyager's signals are still to come.
            assertNull(stores.host, "the destroyed Activity")
            assertFalse(stores.holdsNavigator(old), "a navigator of its composition")
            assertTrue(stores.isRecreating)
            assertFalse(stores.isFinishing)
            current = null
        }
        waitForIdle()
        assertNull(stores.host)
        assertTrue(stores.isRecreating)
        listOf("a", "b").forEach { assertEquals(0, log.single("host", it).clearedCount, "$it carries on") }

        runOnIdle { current = after }
        waitForIdle()
        assertTrue(stores.holdsNavigator(navigator))
        assertFalse(stores.isRecreating)
        assertFalse(stores.isFinishing)
    }

    @Test
    fun `a host that is destroyed for good releases every tab when its composition goes`() = runComposeUiTest {
        val log = Log()
        // A Fragment's view: its store is not cleared with it, so only the composition's end tells.
        val host = FakeHost("host")
        val left = ExitingHost(host, "left", Destination("a", log))
        val right = ExitingHost(host, "right", Destination("b", log))
        var shown by mutableStateOf<List<ExitingHost>?>(listOf(left))
        setContent { shown?.let { Tabs(it) } }
        waitForIdle()
        runOnIdle { left.navigator.push(Destination("c", log)) }
        waitForIdle()
        runOnIdle { shown = listOf(right) }
        waitForIdle()
        val stores = runOnIdle { storesOf(host) }

        runOnIdle {
            host.moveTo(Lifecycle.State.DESTROYED)
            assertNull(stores.host)
            assertTrue(stores.isFinishing)
            assertFalse(stores.isRecreating)
            shown = null
        }
        waitForIdle()
        assertEquals(1, log.single("left", "a").clearedCount, "covered, in the hidden tab")
        assertEquals(1, log.single("left", "c").clearedCount, "in the hidden tab")
        assertEquals(1, log.single("right", "b").clearedCount, "shown")
    }

    @Test
    fun `two navigators with one key in one host keep their covered screens apart`() = runComposeUiTest {
        val log = Log()
        val host = FakeHost("host")
        val a = Destination("a", log)
        val b = Destination("b", log)
        val c = Destination("c", log)
        lateinit var first: Navigator
        lateinit var second: Navigator
        var secondShown by mutableStateOf(false)
        setContent {
            Column {
                // Each is measured, and so composed, on its own, as two ComposeViews in one Activity are.
                BoxWithConstraints { Host(host, a, label = "first") { first = it } }
                if (secondShown) BoxWithConstraints { Host(host, a, label = "second") { second = it } }
            }
        }
        waitForIdle()
        runOnIdle { first.push(b) }
        waitForIdle()

        runOnIdle { secondShown = true }
        waitForIdle()
        assertEquals(first.key, second.key)
        assertEquals(0, log.single("first", "a").clearedCount, "covered by b in the first navigator")
        runOnIdle { second.push(c) }
        waitForIdle()
        runOnIdle { first.push(c) }
        waitForIdle()
        runOnIdle { first.pop() }
        waitForIdle()
        assertEquals(1, log.single("first", "c").clearedCount)
        assertEquals(0, log.single("second", "c").clearedCount)
        listOf("first/a", "first/b", "second/a").map { it.split("/") }.forEach { (label, screen) ->
            assertEquals(0, log.single(label, screen).clearedCount, "$screen in the $label navigator")
        }

        runOnIdle { secondShown = false }
        waitForIdle()
        listOf("a", "c").forEach { assertEquals(1, log.single("second", it).clearedCount, it) }
        listOf("a", "b").forEach { assertEquals(0, log.single("first", it).clearedCount, it) }
        runOnIdle { first.pop() }
        waitForIdle()
        assertEquals(1, log.single("first", "b").clearedCount)
        assertEquals(0, log.single("first", "a").clearedCount)
    }

    @Test
    fun `a navigator that does not dispose what it replaces keeps the store of a hidden screen`() =
        runComposeUiTest {
            val log = Log()
            val host = FakeHost("host")
            val a = Destination("a", log)
            val b = Destination("b", log)
            lateinit var navigator: Navigator
            setContent {
                CompositionLocalProvider(localHost provides host, localLabel provides host.name) {
                    // As Voyager's own TabNavigator does.
                    Navigator(screens = listOf(a), disposeBehavior = NavigatorDisposeBehavior(disposeSteps = false)) {
                        navigator = it
                        CurrentScreen()
                    }
                }
            }
            waitForIdle()
            runOnIdle { navigator.replaceAll(b) }
            waitForIdle()
            assertEquals(0, log.single("host", "a").clearedCount)
            runOnIdle { navigator.replaceAll(a) }
            waitForIdle()
            assertEquals(0, log.single("host", "a").clearedCount, "one view model across both visits")
        }

    private object TabsScreen : Screen {
        override val key: ScreenKey = "tabs"

        @Composable
        override fun Content() = Unit
    }
}

private const val COUNTER = "counter"

@Suppress("UNCHECKED_CAST")
private fun <T> T.deepCopy(): T = when (this) {
    is Map<*, *> -> entries.associate { (key, value) -> key to value.deepCopy() } as T

    is List<*> -> map { it.deepCopy() } as T

    // A screen slot is written in place when the screen hides or the host saves.
    is SavedState -> savedState(this) as T

    else -> this
}
