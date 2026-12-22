package net.sigmabeta.sage.ui.tabshell

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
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
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.dp
import cafe.adriel.voyager.core.screen.Screen
import net.sigmabeta.sage.list.WidthClass
import net.sigmabeta.sage.ui.navscaffold.ShellNavItem
import net.sigmabeta.sage.webshell.BrowserNavigation
import net.sigmabeta.sage.webshell.ShellNavigation
import kotlin.test.Test
import kotlin.test.assertEquals

/** The host passing the shell a different `tabs` list while it is on screen. */
@OptIn(ExperimentalTestApi::class)
class SageTabShellTabListTest {
    private class TextScreen(override val key: String) : Screen {
        @Composable
        override fun Content() = Text("Screen $key")
    }

    private class ListedTab(key: String, label: String, root: Screen) :
        ShellTab(
            navItem = ShellNavItem(key = key, label = label, icon = { Box(Modifier.size(24.dp)) }),
            root = root,
        )

    private class RecordingBrowser : BrowserNavigation<ShellTarget> {
        val reports = mutableListOf<Pair<ShellTarget, Boolean>>()

        override fun onShellReady(shell: ShellNavigation<ShellTarget>) = Unit

        override fun onShellDisposed() = Unit

        override fun onRouteChanged(route: ShellTarget, push: Boolean) {
            reports += route to push
        }

        override fun onBackRequested(): Boolean = false
    }

    private class Harness {
        val homeRoot = TextScreen("home-root")
        val browseRoot = TextScreen("browse-root")
        val browser = RecordingBrowser()
        val routes = mutableListOf<ShellTarget>()
        lateinit var navigator: ShellNavigator
        var tabs by mutableStateOf(tabs())
        var homeTabKey by mutableStateOf("home")

        fun tabs(home: String = "Home", browse: String? = "Browse"): List<ShellTab> = listOfNotNull(
            ListedTab("home", home, homeRoot),
            browse?.let { ListedTab("browse", it, browseRoot) },
        )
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
                CompositionLocalProvider(LocalShellBrowserNavigation provides harness.browser) {
                    SageTabShell(
                        tabs = harness.tabs,
                        widthClass = WidthClass.COMPACT,
                        topBar = topBar,
                        homeTabKey = harness.homeTabKey,
                        onRouteChanged = { harness.routes += it },
                    )
                }
            }
        }
        settle()
        return harness
    }

    private fun ComposeUiTest.assertTopBarTitle(title: String) {
        onNode(hasText(title) and hasAnyAncestor(hasTestTag(SHELL_TOP_BAR_TAG))).assertIsDisplayed()
    }

    @Test
    fun `a new list with a changed label updates the title without a tab switch`() = runComposeUiTest {
        val harness = setupShell()
        assertTopBarTitle("Home")

        runOnIdle { harness.tabs = harness.tabs(home = "Inicio") }
        settle()

        assertTopBarTitle("Inicio")
        navItem("Inicio").assertIsSelected()
        onNodeWithText("Screen home-root").assertIsDisplayed()
        runOnIdle { assertEquals(listOf(ShellTarget("home")), harness.routes) }
    }

    @Test
    fun `a new list keeps the selected tab's stack`() = runComposeUiTest {
        val harness = setupShell()
        navItem("Browse").performClick()
        settle()
        runOnIdle { harness.navigator.push(TextScreen("detail")) }
        settle()

        runOnIdle { harness.tabs = harness.tabs(browse = "Explorar") }
        settle()

        onNodeWithText("Screen detail").assertIsDisplayed()
        assertTopBarTitle("Explorar")
        runOnIdle { harness.navigator.back() }
        settle()
        onNodeWithText("Screen browse-root").assertIsDisplayed()
    }

    @Test
    fun `a navigation waiting for its tab survives a change of the tab keys`() = runComposeUiTest {
        val harness = setupShell()
        runOnIdle {
            harness.navigator.navigateTo(ShellTarget("browse", TextScreen("detail")))
            harness.tabs = harness.tabs() + ListedTab("extra", "Extra", TextScreen("extra-root"))
        }
        settle()

        onNodeWithText("Screen detail").assertIsDisplayed()
        navItem("Browse").assertIsSelected()
    }

    @Test
    fun `a navigation waiting for a tab that is removed is dropped`() = runComposeUiTest {
        val harness = setupShell()
        runOnIdle {
            harness.navigator.navigateTo(ShellTarget("browse", TextScreen("detail")))
            harness.tabs = harness.tabs(browse = null)
        }
        settle()
        onNodeWithText("Screen home-root").assertIsDisplayed()

        // Nothing is left pending: the next route still reaches the browser.
        val settings = TextScreen("settings")
        runOnIdle { harness.navigator.push(settings) }
        settle()
        runOnIdle { assertEquals(ShellTarget("home", settings) to true, harness.browser.reports.last()) }
    }

    @Test
    fun `Back follows a changed home tab`() = runComposeUiTest {
        val harness = setupShell()
        runOnIdle { harness.homeTabKey = "browse" }
        settle()
        runOnIdle { harness.navigator.back() }
        settle()
        onNodeWithText("Screen browse-root").assertIsDisplayed()
    }

    @Test
    fun `a list without the selected tab selects home and rewrites the browser entry`() = runComposeUiTest {
        val harness = setupShell()
        navItem("Browse").performClick()
        settle()
        runOnIdle { harness.navigator.push(TextScreen("detail")) }
        settle()

        runOnIdle { harness.tabs = harness.tabs(browse = null) }
        settle()

        assertTopBarTitle("Home")
        navItem("Home").assertIsSelected()
        onNodeWithText("Screen home-root").assertIsDisplayed()
        onNodeWithText("Screen detail").assertDoesNotExist()
        runOnIdle {
            assertEquals(ShellTarget("home"), harness.navigator.route)
            assertEquals(ShellTarget("home"), harness.routes.last())
            assertEquals(ShellTarget("home") to false, harness.browser.reports.last())
        }

        // A tab that comes back is offered again and reopens at its root.
        runOnIdle { harness.tabs = harness.tabs() }
        settle()
        onNodeWithText("Screen home-root").assertIsDisplayed()
        navItem("Browse").performClick()
        settle()
        onNodeWithText("Screen browse-root").assertIsDisplayed()
    }
}
