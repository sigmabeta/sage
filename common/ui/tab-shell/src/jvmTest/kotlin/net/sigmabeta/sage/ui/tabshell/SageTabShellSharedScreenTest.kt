package net.sigmabeta.sage.ui.tabshell

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.LocalSaveableStateRegistry
import androidx.compose.runtime.saveable.SaveableStateRegistry
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewmodel.compose.viewModel
import cafe.adriel.voyager.core.screen.Screen
import net.sigmabeta.sage.list.WidthClass
import net.sigmabeta.sage.ui.navscaffold.ShellNavItem
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertSame

/** The same screen (same key) on two tabs' stacks, including while a tab switch shows both. */
@OptIn(ExperimentalTestApi::class)
class SageTabShellSharedScreenTest {
    private class CountingViewModel : ViewModel() {
        var clearedCount = 0
            private set

        override fun onCleared() {
            clearedCount++
        }
    }

    private class TextScreen(override val key: String) : Screen {
        @Composable
        override fun Content() = Text("Screen $key")
    }

    /** One composition of [SharedScreen], with its saved counter and per-screen view model. */
    private class Shown(val count: () -> Int, val increment: () -> Unit, val viewModel: CountingViewModel)

    private class SharedScreen(private val shown: MutableMap<String, Shown>) : Screen {
        override val key: String = "shared"

        @Composable
        override fun Content() {
            var count by rememberSaveable { mutableIntStateOf(0) }
            val viewModel = viewModel { CountingViewModel() }
            val tabKey = LocalShellRequestKey.current.tabKey
            DisposableEffect(tabKey, viewModel) {
                shown[tabKey] = Shown({ count }, { count++ }, viewModel)
                onDispose { shown -= tabKey }
            }
            Text("Shared in $tabKey: $count")
        }
    }

    private class SharedTab(key: String, label: String) :
        ShellTab(
            navItem = ShellNavItem(key = key, label = label, icon = { Box(Modifier.size(24.dp)) }),
            root = TextScreen("$key-root"),
        )

    private class Harness {
        val tabs = listOf(SharedTab("a", "Tab A"), SharedTab("b", "Tab B"))

        /** By tab key: every copy of the shared screen in composition right now. */
        val shown = mutableMapOf<String, Shown>()
        lateinit var navigator: ShellNavigator
        var registry by mutableStateOf(newRegistry(null))
        var isShown by mutableStateOf(true)

        fun shared(): Screen = SharedScreen(shown)

        fun newRegistry(restored: Map<String, List<Any?>>?): SaveableStateRegistry =
            SaveableStateRegistry(restoredValues = restored, canBeSaved = { true })
    }

    private fun ComposeUiTest.setupShell(): Harness {
        val harness = Harness()
        val topBar = ShellTopBarOptions(
            menuDescription = "Menu",
            backDescription = "Back",
            onMenu = null,
            actions = {
                val navigator = LocalShellNavigator.current
                SideEffect { harness.navigator = navigator }
            },
        )
        setContent {
            MaterialTheme {
                if (harness.isShown) {
                    CompositionLocalProvider(LocalSaveableStateRegistry provides harness.registry) {
                        SageTabShell(tabs = harness.tabs, widthClass = WidthClass.COMPACT, topBar = topBar)
                    }
                }
            }
        }
        settle()
        return harness
    }

    /** Pushes the shared screen on tab a and counts it up to [count]. */
    private fun ComposeUiTest.pushSharedOnA(harness: Harness, count: Int) {
        runOnIdle { harness.navigator.push(harness.shared()) }
        settle()
        runOnIdle { repeat(count) { harness.shown.getValue("a").increment() } }
        settle()
        onNodeWithText("Shared in a: $count").assertIsDisplayed()
    }

    /** Switches to tab b with the shared screen pushed there too, and stops mid-animation. */
    private fun ComposeUiTest.switchToSharedOnB(harness: Harness) {
        mainClock.autoAdvance = false
        runOnIdle {
            harness.navigator.selectTab("b")
            harness.navigator.push(harness.shared())
        }
        mainClock.advanceTimeBy(MID_SWITCH_MS)
        runOnIdle { assertEquals(setOf("a", "b"), harness.shown.keys, "both tabs are composed mid-switch") }
    }

    @Test
    fun `a tab switch can show one screen key on both tabs, each with its own saved state`() =
        runComposeUiTest {
            val harness = setupShell()
            pushSharedOnA(harness, count = 3)
            switchToSharedOnB(harness)
            runOnIdle {
                assertEquals(3, harness.shown.getValue("a").count())
                assertEquals(0, harness.shown.getValue("b").count())
            }

            mainClock.autoAdvance = true
            settle()
            onNodeWithText("Shared in b: 0").assertIsDisplayed()
            onNodeWithText("Shared in a: 3").assertDoesNotExist()
        }

    @Test
    fun `switching back during the animation revives the first tab's screen, state and view model`() =
        runComposeUiTest {
            val harness = setupShell()
            pushSharedOnA(harness, count = 3)
            val viewModel = runOnIdle { harness.shown.getValue("a").viewModel }
            switchToSharedOnB(harness)

            runOnIdle { harness.navigator.selectTab("a") }
            mainClock.advanceTimeBy(MID_SWITCH_MS)
            mainClock.autoAdvance = true
            settle()

            onNodeWithText("Shared in a: 3").assertIsDisplayed()
            runOnIdle {
                assertEquals(setOf("a"), harness.shown.keys)
                assertSame(viewModel, harness.shown.getValue("a").viewModel)
                assertEquals(0, viewModel.clearedCount)
            }
        }

    @Test
    fun `a covered screen keeps its saved state and view model`() = runComposeUiTest {
        val harness = setupShell()
        pushSharedOnA(harness, count = 2)
        val viewModel = runOnIdle { harness.shown.getValue("a").viewModel }

        runOnIdle { harness.navigator.push(TextScreen("cover")) }
        settle()
        onNodeWithText("Screen cover").assertIsDisplayed()
        runOnIdle { harness.navigator.back() }
        settle()

        onNodeWithText("Shared in a: 2").assertIsDisplayed()
        runOnIdle {
            assertSame(viewModel, harness.shown.getValue("a").viewModel)
            assertEquals(0, viewModel.clearedCount)
        }
    }

    @Test
    fun `popping a screen drops its saved state`() = runComposeUiTest {
        val harness = setupShell()
        pushSharedOnA(harness, count = 2)
        runOnIdle { harness.navigator.back() }
        settle()
        runOnIdle { harness.navigator.push(harness.shared()) }
        settle()
        onNodeWithText("Shared in a: 0").assertIsDisplayed()
    }

    @Test
    fun `a pushed screen's saved state is restored after the host is recreated`() = runComposeUiTest {
        val harness = setupShell()
        pushSharedOnA(harness, count = 4)

        @Suppress("UNCHECKED_CAST")
        val saved = runOnIdle { copyOf(harness.registry.performSave()) as Map<String, List<Any?>> }
        runOnIdle { harness.isShown = false }
        settle()
        runOnIdle {
            harness.registry = harness.newRegistry(saved)
            harness.isShown = true
        }
        settle()

        onNodeWithText("Shared in a: 4").assertIsDisplayed()
    }

    /**
     * The registry hands out live maps, which tearing the shell down would empty; a real host
     * writes them out first.
     */
    private fun copyOf(saved: Any?): Any? = when (saved) {
        is Map<*, *> -> saved.mapValues { (_, value) -> copyOf(value) }
        is List<*> -> saved.map(::copyOf)
        else -> saved
    }

    private companion object {
        /** Inside the tab switch, after the incoming tab has registered and applied its push. */
        const val MID_SWITCH_MS = 64L
    }
}
