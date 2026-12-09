package net.sigmabeta.sage.ui.voyager

import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.LocalSaveableStateRegistry
import androidx.compose.runtime.saveable.SaveableStateRegistry
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.viewmodel.CreationExtras
import androidx.lifecycle.viewmodel.compose.viewModel
import cafe.adriel.voyager.core.screen.Screen
import cafe.adriel.voyager.core.screen.ScreenKey
import cafe.adriel.voyager.navigator.CurrentScreen
import cafe.adriel.voyager.navigator.Navigator
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotSame
import kotlin.test.assertSame

/**
 * Drives [HostScopedScreenStore] with stand-in hosts, so the Android scoping (one Activity's
 * teardown must not clear another's screens) runs on the desktop host with the real Voyager
 * navigator. Desktop Voyager disposes a navigator's screens whenever it leaves composition, which
 * is what an Activity being destroyed for good does on Android.
 */
@OptIn(ExperimentalTestApi::class)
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

    /** One Activity instance: a recreated Activity is a new [FakeHost] sharing the [storeOwner]. */
    private class FakeHost(
        val name: String,
        val storeOwner: StoreOwner = StoreOwner(),
    ) : ScreenStoreHost,
        LifecycleOwner {
        private val registry = LifecycleRegistry.createUnsafe(this).apply {
            currentState = Lifecycle.State.RESUMED
        }

        override val viewModelStoreOwner: ViewModelStoreOwner get() = storeOwner
        override val lifecycle: Lifecycle get() = registry
        override var isChangingConfigurations = false
        override val creationExtras: CreationExtras = CreationExtras.Empty

        fun moveTo(state: Lifecycle.State) {
            registry.currentState = state
        }
    }

    private val localHost = staticCompositionLocalOf<FakeHost> { error("no host") }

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
            val host = localHost.current
            HostScopedScreenStore(host, this) {
                val viewModel = viewModel { TrackedViewModel() }
                log.record(host.name, argument, viewModel, LocalLifecycleOwner.current.lifecycle)
            }
        }
    }

    @Composable
    private fun Host(host: FakeHost, root: Screen, onNavigator: (Navigator) -> Unit) {
        CompositionLocalProvider(localHost provides host) {
            // The same navigator key in both hosts, as two instances of one Activity would have.
            Navigator(root, key = "shell") {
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

        // A rotation: this instance goes, a new one with the same store composes the saved stack.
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
        assertEquals(1, firstB.clearedCount, "a pop after the rotation clears the popped screen")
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
}

@Suppress("UNCHECKED_CAST")
private fun <T> T.deepCopy(): T = when (this) {
    is Map<*, *> -> entries.associate { (key, value) -> key to value.deepCopy() } as T
    is List<*> -> map { it.deepCopy() } as T
    else -> this
}
