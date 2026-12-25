package net.sigmabeta.sage.ui.tabshell

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.dp
import cafe.adriel.voyager.core.screen.Screen
import kotlinx.coroutines.flow.StateFlow
import net.sigmabeta.sage.list.WidthClass
import net.sigmabeta.sage.ui.navscaffold.ShellNavItem
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** The shell applying one-shot native deep links through [ShellDeepLinkEffect]. */
@OptIn(ExperimentalTestApi::class)
class SageTabShellDeepLinkTest {
    private object HomeRoot : Screen {
        override val key: String = "home-root"

        @Composable
        override fun Content() = Text("Home root")
    }

    private object BrowseRoot : Screen {
        override val key: String = "browse-root"

        @Composable
        override fun Content() = Text("Browse root")
    }

    private object FirstDetail : Screen {
        override val key: String = "first-detail"

        @Composable
        override fun Content() = Text("First detail")
    }

    private object SecondDetail : Screen {
        override val key: String = "second-detail"

        @Composable
        override fun Content() = Text("Second detail")
    }

    private class TestTab(key: String, root: Screen) :
        ShellTab(
            navItem = ShellNavItem(key = key, label = key, icon = { Box(Modifier.size(24.dp)) }),
            root = root,
        )

    private val first = ShellTarget("home", FirstDetail)
    private val second = ShellTarget("home", SecondDetail)

    /** A mutable source that records every consume the shell asks for. */
    private class RecordingSource(initial: ShellTarget? = null) : ShellDeepLinkSource {
        private val mutable = MutableShellDeepLinkSource(initial)
        val consumed = mutableListOf<ShellTarget>()
        override val pending: StateFlow<ShellTarget?> = mutable.pending

        fun offer(target: ShellTarget?) = mutable.offer(target)

        override fun consume(applied: ShellTarget) {
            consumed += applied
            mutable.consume(applied)
        }
    }

    private class Harness(initial: ShellTarget? = null) {
        val tabs = listOf(TestTab("home", HomeRoot), TestTab("browse", BrowseRoot))
        val source = RecordingSource(initial)
        var navigator by mutableStateOf<ShellNavigator?>(null)
        var isShown by mutableStateOf(true)
        var onNavigate: (ShellTarget) -> Unit = {}
    }

    private fun ComposeUiTest.setupShell(harness: Harness) {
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
                    val realNavigator = harness.navigator
                    val effectNavigator = remember(realNavigator) {
                        realNavigator?.let { real ->
                            object : ShellNavigator by real {
                                override fun navigateTo(target: ShellTarget) {
                                    harness.onNavigate(target)
                                    real.navigateTo(target)
                                }
                            }
                        }
                    }
                    ShellDeepLinkEffect(harness.source, effectNavigator)
                    SageTabShell(
                        tabs = harness.tabs,
                        widthClass = WidthClass.COMPACT,
                        topBar = topBar,
                    )
                }
            }
        }
        settle()
    }

    /** Tears the shell down and shows a fresh one with the same source. */
    private fun ComposeUiTest.recreateShell(harness: Harness) {
        runOnIdle {
            harness.isShown = false
            harness.navigator = null
        }
        settle()
        runOnIdle { harness.isShown = true }
        settle()
    }

    @Test
    fun `a target pending before the shell opens is applied once`() = runComposeUiTest {
        val harness = Harness(initial = first)
        setupShell(harness)

        onNodeWithText("First detail").assertIsDisplayed()
        assertNull(harness.source.pending.value)
        assertEquals(listOf(first), harness.source.consumed)
        assertEquals(first, harness.navigator?.route)
    }

    @Test
    fun `a target offered after the shell opens is applied`() = runComposeUiTest {
        val harness = Harness()
        setupShell(harness)
        onNodeWithText("Home root").assertIsDisplayed()

        runOnIdle { harness.source.offer(first) }
        settle()

        onNodeWithText("First detail").assertIsDisplayed()
        assertNull(harness.source.pending.value)
        assertEquals(listOf(first), harness.source.consumed)
    }

    @Test
    fun `a recreated shell with the same consumed source does not replay it`() = runComposeUiTest {
        val harness = Harness(initial = first)
        setupShell(harness)
        onNodeWithText("First detail").assertIsDisplayed()

        runOnIdle { harness.navigator?.back() }
        settle()
        onNodeWithText("Home root").assertIsDisplayed()

        recreateShell(harness)

        onNodeWithText("Home root").assertIsDisplayed()
        onNodeWithText("First detail").assertDoesNotExist()
        assertNull(harness.source.pending.value)
        assertEquals(listOf(first), harness.source.consumed)
    }

    @Test
    fun `a second offer made while the first is applied is not lost`() = runComposeUiTest {
        val harness = Harness(initial = first)
        harness.onNavigate = { target ->
            if (target == first) harness.source.offer(second)
        }
        setupShell(harness)

        onNodeWithText("Second detail").assertIsDisplayed()
        onNodeWithText("First detail").assertDoesNotExist()
        assertNull(harness.source.pending.value)
        assertEquals(listOf(first, second), harness.source.consumed)
    }
}
