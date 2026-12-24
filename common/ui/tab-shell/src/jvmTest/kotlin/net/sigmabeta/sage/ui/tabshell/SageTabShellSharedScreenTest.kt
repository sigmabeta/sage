package net.sigmabeta.sage.ui.tabshell

import androidx.compose.foundation.clickable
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
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewmodel.compose.viewModel
import cafe.adriel.voyager.core.screen.Screen
import net.sigmabeta.sage.list.WidthClass
import net.sigmabeta.sage.ui.navscaffold.ShellNavItem
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotSame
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

    /** A tab root with saved state of its own, counted up by clicking it. */
    private class CountingRoot(override val key: String) : Screen {
        @Composable
        override fun Content() {
            var count by rememberSaveable { mutableIntStateOf(0) }
            Text("Root $key: $count", Modifier.clickable { count++ })
        }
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
            root = CountingRoot(key),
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
    private fun ComposeUiTest.pushSharedOnA(harness: Harness, count: Int) = pushShared(harness, "a", count)

    /** Pushes the shared screen on [tabKey], the selected tab, and counts it up to [count]. */
    private fun ComposeUiTest.pushShared(harness: Harness, tabKey: String, count: Int) {
        runOnIdle { harness.navigator.push(harness.shared()) }
        settle()
        runOnIdle { repeat(count) { harness.shown.getValue(tabKey).increment() } }
        settle()
        onNodeWithText("Shared in $tabKey: $count").assertIsDisplayed()
    }

    private fun ComposeUiTest.select(harness: Harness, tabKey: String) {
        runOnIdle { harness.navigator.selectTab(tabKey) }
        settle()
    }

    /** Tears the shell down and shows it again from the state it saved. */
    private fun ComposeUiTest.recreateHost(harness: Harness) {
        @Suppress("UNCHECKED_CAST")
        val saved = runOnIdle { copyOf(harness.registry.performSave()) as Map<String, List<Any?>> }
        runOnIdle { harness.isShown = false }
        settle()
        runOnIdle {
            harness.registry = harness.newRegistry(saved)
            harness.isShown = true
        }
        settle()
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

        recreateHost(harness)

        onNodeWithText("Shared in a: 4").assertIsDisplayed()
    }

    @Test
    fun `a tab reopened at its root drops its pushed screen's saved state`() = runComposeUiTest {
        val harness = setupShell()
        pushSharedOnA(harness, count = 3)
        select(harness, "b")
        select(harness, "a")

        pushSharedOnA(harness, count = 0)
    }

    @Test
    fun `a tab reopened at its root drops its copy after another tab popped its own`() = runComposeUiTest {
        val harness = setupShell()
        pushSharedOnA(harness, count = 3)
        select(harness, "b")
        pushShared(harness, "b", count = 0)
        runOnIdle { harness.navigator.back() }
        settle()
        select(harness, "a")

        pushSharedOnA(harness, count = 0)
    }

    @Test
    fun `a tab reopened at its root after the host is recreated drops its pushed screen's saved state`() =
        runComposeUiTest {
            val harness = setupShell()
            pushSharedOnA(harness, count = 3)
            select(harness, "b")
            recreateHost(harness)
            select(harness, "a")

            pushSharedOnA(harness, count = 0)
        }

    @Test
    fun `a tab reopened at its root keeps the root's saved state`() = runComposeUiTest {
        val harness = setupShell()
        onNodeWithText("Root a: 0").performClick()
        settle()
        pushSharedOnA(harness, count = 3)
        select(harness, "b")
        select(harness, "a")

        onNodeWithText("Root a: 1").assertIsDisplayed()
    }

    @Test
    fun `a tab's reset keeps the saved state of the other tab's copy of the screen`() = runComposeUiTest {
        val harness = setupShell()
        pushSharedOnA(harness, count = 3)
        select(harness, "b")
        pushShared(harness, "b", count = 5)

        // Tab a reopens at its root while tab b, still showing its copy, animates out.
        mainClock.autoAdvance = false
        runOnIdle { harness.navigator.selectTab("a") }
        mainClock.advanceTimeBy(MID_SWITCH_MS)
        runOnIdle { assertEquals(5, harness.shown.getValue("b").count()) }
        runOnIdle { harness.navigator.selectTab("b") }
        mainClock.autoAdvance = true
        settle()

        onNodeWithText("Shared in b: 5").assertIsDisplayed()
    }

    @Test
    fun `a screen open on two tabs has a view model on each, and a tab's reset clears only its own`() =
        runComposeUiTest {
            val harness = setupShell()
            pushSharedOnA(harness, count = 0)
            val onA = runOnIdle { harness.shown.getValue("a").viewModel }
            select(harness, "b")
            pushShared(harness, "b", count = 0)
            val onB = runOnIdle { harness.shown.getValue("b").viewModel }
            assertNotSame(onA, onB)

            // Tab a reopens at its root while tab b, still showing its copy, animates out and back in.
            mainClock.autoAdvance = false
            runOnIdle { harness.navigator.selectTab("a") }
            mainClock.advanceTimeBy(MID_SWITCH_MS)
            runOnIdle { harness.navigator.selectTab("b") }
            mainClock.autoAdvance = true
            settle()

            onNodeWithText("Shared in b: 0").assertIsDisplayed()
            runOnIdle {
                assertSame(onB, harness.shown.getValue("b").viewModel)
                assertEquals(0, onB.clearedCount, "tab b still shows its copy")
                assertEquals(1, onA.clearedCount, "tab a dropped its copy")
            }
        }

    @Test
    fun `every view model is cleared once when the shell goes away`() = runComposeUiTest {
        val harness = setupShell()
        pushSharedOnA(harness, count = 0)
        val onA = runOnIdle { harness.shown.getValue("a").viewModel }
        select(harness, "b")
        pushShared(harness, "b", count = 0)
        val onB = runOnIdle { harness.shown.getValue("b").viewModel }

        runOnIdle { harness.isShown = false }
        settle()

        runOnIdle { assertEquals(listOf(1, 1), listOf(onA.clearedCount, onB.clearedCount)) }
    }

    @Test
    fun `popping a screen keeps the state and view model of one whose key begins with its key`() = runComposeUiTest {
        val harness = setupShell()
        pushSharedOnA(harness, count = 3)
        val viewModel = runOnIdle { harness.shown.getValue("a").viewModel }
        // "share" is a prefix of "shared".
        runOnIdle { harness.navigator.push(TextScreen("share")) }
        settle()
        runOnIdle { harness.navigator.back() }
        settle()

        onNodeWithText("Shared in a: 3").assertIsDisplayed()
        runOnIdle {
            assertSame(viewModel, harness.shown.getValue("a").viewModel)
            assertEquals(0, viewModel.clearedCount)
        }
    }

    @Test
    fun `a covered screen's saved state is restored after the host is recreated`() = runComposeUiTest {
        val harness = setupShell()
        pushSharedOnA(harness, count = 4)
        runOnIdle { harness.navigator.push(TextScreen("cover")) }
        settle()

        recreateHost(harness)
        onNodeWithText("Screen cover").assertIsDisplayed()
        runOnIdle { harness.navigator.back() }
        settle()

        onNodeWithText("Shared in a: 4").assertIsDisplayed()
    }

    @Test
    fun `a covered screen popped unseen after the host is recreated drops its saved state`() = runComposeUiTest {
        val harness = setupShell()
        pushSharedOnA(harness, count = 4)
        runOnIdle { harness.navigator.push(TextScreen("cover")) }
        settle()

        recreateHost(harness)
        // A tap on the selected tab pops both at once, so the shared screen is never shown again.
        select(harness, "a")
        onNodeWithText("Root a: 0").assertIsDisplayed()

        pushSharedOnA(harness, count = 0)
    }

    /** Pops the shared screen on tab a, and stops while it still slides out. */
    private fun ComposeUiTest.popSharedMidSlide(harness: Harness) {
        mainClock.autoAdvance = false
        runOnIdle { harness.navigator.back() }
        mainClock.advanceTimeBy(MID_SWITCH_MS)
        runOnIdle { assertEquals(setOf("a"), harness.shown.keys, "the popped screen still slides out") }
    }

    @Test
    fun `a screen pushed again while its pop still slides keeps its state when it is covered`() = runComposeUiTest {
        val harness = setupShell()
        pushSharedOnA(harness, count = 3)
        popSharedMidSlide(harness)
        runOnIdle { harness.navigator.push(harness.shared()) }
        mainClock.autoAdvance = true
        settle()
        val count = runOnIdle { harness.shown.getValue("a").count() }
        val viewModel = runOnIdle { harness.shown.getValue("a").viewModel }
        runOnIdle { repeat(2) { harness.shown.getValue("a").increment() } }
        settle()

        runOnIdle { harness.navigator.push(TextScreen("cover")) }
        settle()
        runOnIdle { harness.navigator.back() }
        settle()

        onNodeWithText("Shared in a: ${count + 2}").assertIsDisplayed()
        runOnIdle {
            assertSame(viewModel, harness.shown.getValue("a").viewModel)
            assertEquals(0, viewModel.clearedCount)
        }
    }

    @Test
    fun `a screen popped just before a tab switch does not come back with its old state`() = runComposeUiTest {
        val harness = setupShell()
        pushSharedOnA(harness, count = 3)
        popSharedMidSlide(harness)
        mainClock.autoAdvance = true
        runOnIdle { harness.navigator.selectTab("b") }
        settle()
        select(harness, "a")

        pushSharedOnA(harness, count = 0)
    }

    @Test
    fun `a screen popped just before the host is recreated does not come back with its old state`() =
        runComposeUiTest {
            val harness = setupShell()
            pushSharedOnA(harness, count = 3)
            popSharedMidSlide(harness)
            mainClock.autoAdvance = true
            recreateHost(harness)

            pushSharedOnA(harness, count = 0)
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
