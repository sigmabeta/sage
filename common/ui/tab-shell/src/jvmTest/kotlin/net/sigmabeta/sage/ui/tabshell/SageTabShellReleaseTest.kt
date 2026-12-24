package net.sigmabeta.sage.ui.tabshell

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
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
import cafe.adriel.voyager.navigator.Navigator
import net.sigmabeta.sage.list.WidthClass
import net.sigmabeta.sage.ui.navscaffold.ShellNavItem
import net.sigmabeta.sage.ui.voyager.WithPerScreenViewModelStore
import kotlin.test.Test
import kotlin.test.assertEquals

/** What becomes of the tabs' view models and saved state when a tab, or the whole shell, goes for good. */
@OptIn(ExperimentalTestApi::class)
class SageTabShellReleaseTest {
    private class TrackedViewModel : ViewModel() {
        var clearedCount = 0
            private set

        override fun onCleared() {
            clearedCount++
        }
    }

    /** Every view model made, by screen key: the screen's own one and the tab's shared one. */
    private val made = mutableMapOf<String, MutableList<TrackedViewModel>>()

    private fun make(key: String) = TrackedViewModel().also { made.getOrPut(key) { mutableListOf() } += it }

    private fun cleared(key: String) = made.getValue(key).map { it.clearedCount }

    private inner class CountingScreen(override val key: String) : Screen {
        @Composable
        override fun Content() {
            var count by rememberSaveable { mutableIntStateOf(0) }
            viewModel { make(key) }
            viewModel(viewModelStoreOwner = shellTabViewModelStoreOwner()) { make("$key shared") }
            Text("Screen $key: $count", Modifier.clickable { count++ })
        }
    }

    private class PlainScreen(override val key: String, private val body: @Composable () -> Unit) : Screen {
        @Composable
        override fun Content() = body()
    }

    private class TestTab(key: String, root: Screen) :
        ShellTab(
            navItem = ShellNavItem(key = key, label = "Tab $key", icon = { Box(Modifier.size(24.dp)) }),
            root = root,
        )

    /** "a" is the start of "ab", so that nothing may match keys by how they begin. */
    private val allTabs = listOf("home", "a", "ab").map { TestTab(it, CountingScreen(it)) }
    private var tabs by mutableStateOf(allTabs)
    private lateinit var shell: ShellNavigator

    @Composable
    private fun Shell() {
        val topBar = ShellTopBarOptions(
            menuDescription = "Menu",
            backDescription = "Back",
            onMenu = null,
            actions = {
                val navigator = LocalShellNavigator.current
                SideEffect { shell = navigator }
            },
        )
        SageTabShell(tabs = tabs, widthClass = WidthClass.COMPACT, topBar = topBar)
    }

    /** Shows each tab in turn and counts its root to 1, ending on [last]. */
    private fun ComposeUiTest.visitTabs(last: String) {
        (allTabs.map { it.key } - last + last).forEach { key ->
            select(key)
            onNodeWithText("Screen $key: 0").performClick()
            settle()
        }
    }

    private fun ComposeUiTest.select(key: String) {
        runOnIdle { shell.selectTab(key) }
        settle()
    }

    private fun ComposeUiTest.assertRemovedTabIsFresh() {
        assertEquals(listOf(1), cleared("a"), "the removed tab's root")
        assertEquals(listOf(1), cleared("a shared"), "the removed tab's shared view model")
        listOf("home", "ab").forEach { assertEquals(listOf(0), cleared(it), "tab $it stays") }

        runOnIdle { tabs = allTabs }
        settle()
        select("a")
        onNodeWithText("Screen a: 0").assertIsDisplayed()
        assertEquals(listOf(1, 0), cleared("a"), "a tab that comes back has a view model of its own")
        select("ab")
        onNodeWithText("Screen ab: 1").assertIsDisplayed()
        assertEquals(listOf(0), cleared("ab"))
    }

    @Test
    fun `a hidden tab that is removed is released, and is fresh when it comes back`() = runComposeUiTest {
        setContent { MaterialTheme { Shell() } }
        settle()
        visitTabs(last = "home")

        runOnIdle { tabs = allTabs.filterNot { it.key == "a" } }
        settle()
        assertRemovedTabIsFresh()
    }

    @Test
    fun `the selected tab that is removed is released, and is fresh when it comes back`() = runComposeUiTest {
        setContent { MaterialTheme { Shell() } }
        settle()
        visitTabs(last = "a")

        runOnIdle { tabs = allTabs.filterNot { it.key == "a" } }
        settle()
        onNodeWithText("Screen home: 1").assertIsDisplayed()
        assertRemovedTabIsFresh()
    }

    @Test
    fun `a new list with the same tabs releases nothing`() = runComposeUiTest {
        setContent { MaterialTheme { Shell() } }
        settle()
        visitTabs(last = "home")

        runOnIdle { tabs = allTabs.map { TestTab(it.key, it.root) } }
        settle()
        select("a")
        onNodeWithText("Screen a: 1").assertIsDisplayed()
        listOf("home", "a", "ab").forEach { assertEquals(listOf(0), cleared(it)) }
    }

    @Test
    fun `a shell on a screen of another navigator is kept while covered and released with that screen`() =
        runComposeUiTest {
            lateinit var outer: Navigator
            setContent {
                MaterialTheme {
                    Navigator(PlainScreen("start") { Text("Start") }) { navigator ->
                        outer = navigator
                        val screen = navigator.lastItem
                        navigator.saveableState("outer", screen) {
                            WithPerScreenViewModelStore(screen) { screen.Content() }
                        }
                    }
                }
            }
            settle()
            runOnIdle { outer.push(PlainScreen("host") { Shell() }) }
            settle()
            visitTabs(last = "home")

            runOnIdle { outer.push(PlainScreen("cover") { Text("Cover") }) }
            settle()
            allTabs.forEach { assertEquals(listOf(0), cleared(it.key), "covered, not popped") }

            // Both go at once, so the shell is not composed when its screen leaves the stack.
            runOnIdle { outer.popUntilRoot() }
            settle()
            allTabs.forEach { tab ->
                assertEquals(listOf(1), cleared(tab.key), "tab ${tab.key}")
                assertEquals(listOf(1), cleared("${tab.key} shared"), "tab ${tab.key}, shared")
            }
        }
}
