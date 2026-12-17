package net.sigmabeta.sage.ui.tabshell

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.mutableStateOf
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

/** Pushed-screen access to the tab root's view model through [shellTabViewModelStoreOwner]. */
@OptIn(ExperimentalTestApi::class)
class ShellTabViewModelStoreTest {
    private class TrackedViewModel : ViewModel() {
        var clearedCount = 0
            private set

        override fun onCleared() {
            clearedCount++
        }
    }

    /** What each screen key resolved, in order: its tab's shared view model and its own. */
    private class Log {
        val shared = mutableMapOf<String, MutableList<TrackedViewModel>>()
        val own = mutableMapOf<String, MutableList<TrackedViewModel>>()

        fun sharedOf(key: String) = shared.getValue(key).distinct().single()

        fun ownOf(key: String) = own.getValue(key).distinct().single()

        fun lastSharedOf(key: String) = shared.getValue(key).last()
    }

    /** Resolves the tab's shared view model and its own per-screen one on every composition. */
    private class RecordingScreen(override val key: String, private val log: Log) : Screen {
        @Composable
        override fun Content() {
            val shared = viewModel(viewModelStoreOwner = shellTabViewModelStoreOwner()) { TrackedViewModel() }
            val own = viewModel { TrackedViewModel() }
            SideEffect {
                log.shared.getOrPut(key) { mutableListOf() } += shared
                log.own.getOrPut(key) { mutableListOf() } += own
            }
            Text("Screen $key")
        }
    }

    private class TestTab(
        key: String,
        root: Screen,
    ) : ShellTab(
        navItem = ShellNavItem(
            key = key,
            label = key.replaceFirstChar { it.uppercase() },
            icon = { Box(Modifier.size(24.dp)) },
        ),
        root = root,
    )

    private class Harness(val log: Log) {
        var navigator: ShellNavigator? = null
        val tick = mutableStateOf(0)
    }

    private fun ComposeUiTest.setupShell(): Harness {
        val harness = Harness(Log())
        val tabs = listOf(
            TestTab("home", RecordingScreen("home-root", harness.log)),
            TestTab("browse", RecordingScreen("browse-root", harness.log)),
        )
        val platformBack = RecordingPlatformBack()
        setContent {
            MaterialTheme {
                CompositionLocalProvider(LocalShellPlatformBack provides platformBack) {
                    SageTabShell(
                        tabs = tabs,
                        widthClass = WidthClass.COMPACT,
                        topBar = ShellTopBarOptions(
                            menuDescription = "Menu",
                            backDescription = "Back",
                            onMenu = null,
                            actions = {
                                // Reading tick makes ordinary recompositions reachable from the tests.
                                check(harness.tick.value >= 0)
                                val navigation = LocalShellNavigator.current
                                SideEffect { harness.navigator = navigation }
                            },
                        ),
                    )
                }
            }
        }
        settle()
        return harness
    }

    private fun ComposeUiTest.push(harness: Harness, key: String) {
        runOnIdle { harness.navigator!!.push(RecordingScreen(key, harness.log)) }
        settle()
    }

    private fun ComposeUiTest.pop(harness: Harness) {
        runOnIdle { harness.navigator!!.pop() }
        settle()
    }

    @Test
    fun `a pushed screen resolves its tab root's shared view model`() = runComposeUiTest {
        val harness = setupShell()
        val log = harness.log
        push(harness, "home-detail")
        onNodeWithText("Screen home-detail").assertIsDisplayed()

        assertSame(log.sharedOf("home-root"), log.sharedOf("home-detail"))
        assertEquals(0, log.sharedOf("home-root").clearedCount)
    }

    @Test
    fun `each screen still has its own per-screen view model`() = runComposeUiTest {
        val harness = setupShell()
        val log = harness.log
        push(harness, "home-detail")

        assertNotSame(log.ownOf("home-root"), log.ownOf("home-detail"))
        assertNotSame(log.sharedOf("home-root"), log.ownOf("home-root"))
        assertNotSame(log.sharedOf("home-detail"), log.ownOf("home-detail"))

        val detailOwn = log.ownOf("home-detail")
        pop(harness)
        assertEquals(1, detailOwn.clearedCount, "the pushed screen's own store is cleared on pop")
        assertEquals(0, log.sharedOf("home-root").clearedCount, "the tab's shared store is not")
    }

    @Test
    fun `the shared view model survives pops, recomposition and leaving and returning to the tab`() =
        runComposeUiTest {
            val harness = setupShell()
            val log = harness.log
            val shared = log.lastSharedOf("home-root")

            push(harness, "home-detail")
            runOnIdle { harness.tick.value++ }
            settle()
            pop(harness)
            assertSame(shared, log.lastSharedOf("home-root"))

            push(harness, "home-detail")
            navItem("Browse").performClick()
            settle()
            onNodeWithText("Screen browse-root").assertIsDisplayed()
            navItem("Home").performClick()
            settle()
            // The tab reopens at its root, which still resolves the same instance.
            onNodeWithText("Screen home-root").assertIsDisplayed()
            assertSame(shared, log.lastSharedOf("home-root"))
            push(harness, "home-detail-2")
            assertSame(shared, log.sharedOf("home-detail-2"))
            assertEquals(0, shared.clearedCount)
        }

    @Test
    fun `two tabs have two shared view models`() = runComposeUiTest {
        val harness = setupShell()
        val log = harness.log
        navItem("Browse").performClick()
        settle()
        push(harness, "browse-detail")

        assertSame(log.sharedOf("browse-root"), log.sharedOf("browse-detail"))
        assertNotSame(log.sharedOf("home-root"), log.sharedOf("browse-root"))
    }
}
