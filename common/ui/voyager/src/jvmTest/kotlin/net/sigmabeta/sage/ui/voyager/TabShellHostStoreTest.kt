package net.sigmabeta.sage.ui.voyager

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.viewmodel.CreationExtras
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.savedstate.SavedStateRegistry
import cafe.adriel.voyager.core.screen.Screen
import cafe.adriel.voyager.core.screen.ScreenKey
import net.sigmabeta.sage.list.WidthClass
import net.sigmabeta.sage.ui.navscaffold.ShellNavItem
import net.sigmabeta.sage.ui.tabshell.LocalShellNavigator
import net.sigmabeta.sage.ui.tabshell.SageTabShell
import net.sigmabeta.sage.ui.tabshell.ShellNavigator
import net.sigmabeta.sage.ui.tabshell.ShellTab
import net.sigmabeta.sage.ui.tabshell.ShellTopBarOptions
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals

/** The real `SageTabShell` on the Android store, with one stand-in host per shell. */
@OptIn(ExperimentalTestApi::class)
class TabShellHostStoreTest {
    private class TrackedViewModel : ViewModel() {
        var clearedCount = 0
            private set

        override fun onCleared() {
            clearedCount++
        }
    }

    private class FakeHost :
        ScreenStoreHost,
        ViewModelStoreOwner,
        LifecycleOwner {
        private val registry = LifecycleRegistry.createUnsafe(this).apply { currentState = Lifecycle.State.RESUMED }
        override val viewModelStore = ViewModelStore()
        override val viewModelStoreOwner: ViewModelStoreOwner get() = this
        override val lifecycle: Lifecycle get() = registry
        override val isChangingConfigurations = false
        override val creationExtras: CreationExtras = CreationExtras.Empty
        override val savedStateRegistry: SavedStateRegistry? = null
    }

    /** A shell with the tabs "home", "a" and "b", and every view model its screens made, by name. */
    private inner class Shell {
        val host = FakeHost().also { hosts += it }
        private val hostForScreen: () -> ScreenStoreHost = { object : ScreenStoreHost by host {} }
        lateinit var navigator: ShellNavigator
        private val made = mutableMapOf<String, MutableSet<TrackedViewModel>>()
        private val allTabs = listOf("home", "a", "b").map { Tab(it, NamedScreen(it, it)) }
        private var tabs by mutableStateOf(allTabs)

        /** The screen with key "shared"; [name] tells its copies apart. */
        fun shared(name: String): Screen = NamedScreen("shared", name)

        fun removeTab(key: String) {
            tabs = allTabs.filterNot { it.key == key }
        }

        fun cleared(name: String): List<Int> = made.getValue(name).map { it.clearedCount }

        @Composable
        fun Content() {
            val topBar = ShellTopBarOptions(
                menuDescription = "Menu",
                backDescription = "Back",
                onMenu = null,
                actions = {
                    val current = LocalShellNavigator.current
                    SideEffect { navigator = current }
                },
            )
            CompositionLocalProvider(LocalScreenStoreHost provides hostForScreen) {
                SageTabShell(tabs = tabs, widthClass = WidthClass.COMPACT, topBar = topBar)
            }
        }

        private inner class NamedScreen(override val key: ScreenKey, private val name: String) : Screen {
            @Composable
            override fun Content() {
                val viewModel = viewModel { TrackedViewModel() }
                SideEffect { made.getOrPut(name) { mutableSetOf() } += viewModel }
                Text(name)
            }
        }
    }

    private class Tab(key: String, root: Screen) :
        ShellTab(
            navItem = ShellNavItem(key = key, label = key, icon = { Box(Modifier.size(24.dp)) }),
            root = root,
        )

    private val hosts = mutableListOf<FakeHost>()

    @AfterTest
    fun clearHosts() = hosts.forEach { it.viewModelStore.clear() }

    private fun ComposeUiTest.show(vararg shells: Shell) {
        setContent {
            MaterialTheme {
                Row { shells.forEach { Box(Modifier.width(400.dp)) { it.Content() } } }
            }
        }
        waitForIdle()
    }

    private fun ComposeUiTest.onShell(shell: Shell, action: ShellNavigator.() -> Unit) {
        runOnIdle { shell.navigator.action() }
        waitForIdle()
    }

    @Test
    fun `a tab tapped while another tab's pop slides releases its own copy of the screen`() = runComposeUiTest {
        val shell = Shell()
        show(shell)
        onShell(shell) { selectTab("a") }
        onShell(shell) { push(shell.shared("shared on a")) }
        onShell(shell) { selectTab("b") }
        onShell(shell) { push(shell.shared("shared on b")) }

        mainClock.autoAdvance = false
        runOnIdle { shell.navigator.back() }
        mainClock.advanceTimeBy(MID_SLIDE_MS)
        assertEquals(listOf(0), shell.cleared("shared on b"), "still slides out")
        runOnIdle { shell.navigator.selectTab("a") }
        mainClock.autoAdvance = true
        waitForIdle()

        assertEquals(listOf(1), shell.cleared("shared on a"))
        assertEquals(listOf(1), shell.cleared("shared on b"))
        listOf("home", "a", "b").forEach { assertEquals(listOf(0), shell.cleared(it), "root $it") }
    }

    @Test
    fun `a tab's reset leaves the same screen in another host's hidden tab alone`() = runComposeUiTest {
        val first = Shell()
        val second = Shell()
        show(first, second)
        listOf(first, second).forEach { shell ->
            onShell(shell) { selectTab("a") }
            onShell(shell) { push(shell.shared("shared")) }
            onShell(shell) { selectTab("b") }
        }

        onShell(first) { selectTab("a") }
        assertEquals(listOf(1), first.cleared("shared"))
        assertEquals(listOf(0), second.cleared("shared"), "still in the other host's stack")
    }

    @Test
    fun `a removed tab is released in its own host only`() = runComposeUiTest {
        val first = Shell()
        val second = Shell()
        show(first, second)
        listOf(first, second).forEach { shell ->
            onShell(shell) { selectTab("a") }
            onShell(shell) { push(shell.shared("shared")) }
            onShell(shell) { selectTab("home") }
        }

        runOnIdle { first.removeTab("a") }
        waitForIdle()
        listOf("a", "shared").forEach { name ->
            assertEquals(listOf(1), first.cleared(name), "$name in the host that removed the tab")
            assertEquals(listOf(0), second.cleared(name), "$name in the host that still has it")
        }
        assertEquals(listOf(0), first.cleared("home"))
    }

    @Test
    fun `a removed tab is released while another host is going away`() = runComposeUiTest {
        val shell = Shell()
        val leaving = Shell()
        show(shell, leaving)
        onShell(shell) { selectTab("a") }
        onShell(shell) { selectTab("home") }

        runOnIdle {
            leaving.host.viewModelStore.clear()
            shell.removeTab("a")
        }
        waitForIdle()
        assertEquals(listOf(1), shell.cleared("a"))
    }

    @Test
    fun `a tab removed while another tab's pop slides is released`() = runComposeUiTest {
        val shell = Shell()
        show(shell)
        onShell(shell) { selectTab("a") }
        onShell(shell) { push(shell.shared("shared on a")) }
        onShell(shell) { selectTab("b") }
        onShell(shell) { push(shell.shared("shared on b")) }

        mainClock.autoAdvance = false
        runOnIdle { shell.navigator.back() }
        mainClock.advanceTimeBy(MID_SLIDE_MS)
        runOnIdle { shell.removeTab("a") }
        mainClock.advanceTimeBy(MID_SLIDE_MS)
        mainClock.autoAdvance = true
        waitForIdle()

        assertEquals(listOf(1), shell.cleared("a"))
        assertEquals(listOf(1), shell.cleared("shared on a"))
        assertEquals(listOf(1), shell.cleared("shared on b"))
        assertEquals(listOf(0), shell.cleared("b"))
    }
}

/** Into a push or pop slide, or a tab switch, but not through it. */
private const val MID_SLIDE_MS = 64L
