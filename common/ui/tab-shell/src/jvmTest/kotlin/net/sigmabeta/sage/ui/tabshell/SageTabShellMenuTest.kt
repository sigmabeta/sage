package net.sigmabeta.sage.ui.tabshell

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.dp
import cafe.adriel.voyager.core.screen.Screen
import net.sigmabeta.sage.list.WidthClass
import net.sigmabeta.sage.ui.navscaffold.ShellNavItem
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** The top bar's Menu action, which receives the shell's own navigator. */
@OptIn(ExperimentalTestApi::class)
class SageTabShellMenuTest {
    private class TextScreen(override val key: String) : Screen {
        @Composable
        override fun Content() = Text("Screen $key")
    }

    private class MenuTab(key: String, label: String) :
        ShellTab(
            navItem = ShellNavItem(key = key, label = label, icon = { Box(Modifier.size(24.dp)) }),
            root = TextScreen("$key-root"),
        )

    private val tabs = listOf(MenuTab("home", "Home"), MenuTab("browse", "Browse"))
    private val settings = TextScreen("settings")

    private fun ComposeUiTest.setupShell(topBar: ShellTopBarOptions, onRoute: (ShellTarget) -> Unit = {}) {
        setContent {
            MaterialTheme {
                SageTabShell(
                    tabs = tabs,
                    widthClass = WidthClass.COMPACT,
                    topBar = topBar,
                    onRouteChanged = onRoute,
                )
            }
        }
    }

    @Test
    fun `Menu pushes on the active tab on the first frame`() = runComposeUiTest {
        val routes = mutableListOf<ShellTarget>()
        mainClock.autoAdvance = false
        setupShell(
            topBar = ShellTopBarOptions(
                menuDescription = "Menu",
                backDescription = "Back",
                onMenu = { navigator -> navigator.push(settings) },
            ),
            onRoute = { routes += it },
        )
        onNodeWithContentDescription("Menu").performClick()
        mainClock.autoAdvance = true
        settle()

        onNodeWithText("Screen settings").assertIsDisplayed()
        runOnIdle { assertEquals(ShellTarget("home", settings), routes.last()) }
    }

    @Test
    fun `Menu pushes on the tab that is active when it is tapped`() = runComposeUiTest {
        val routes = mutableListOf<ShellTarget>()
        setupShell(
            topBar = ShellTopBarOptions(
                menuDescription = "Menu",
                backDescription = "Back",
                onMenu = { it.push(settings) },
            ),
            onRoute = { routes += it },
        )
        settle()
        navItem("Browse").performClick()
        settle()
        onNodeWithContentDescription("Menu").performClick()
        settle()

        onNodeWithText("Screen settings").assertIsDisplayed()
        runOnIdle { assertEquals(ShellTarget("browse", settings), routes.last()) }
    }

    @Test
    fun `callers that ignore the navigator still compile and run`() = runComposeUiTest {
        var clicks = 0
        val onOpenMenu: () -> Unit = { clicks++ }
        val literal = ShellTopBarOptions(menuDescription = "Menu", backDescription = "Back", onMenu = { clicks++ })
        val positional = ShellTopBarOptions("Menu", "Back", { clicks++ })
        val value = ShellTopBarOptions(menuDescription = "Menu", backDescription = "Back", onMenu = onOpenMenu)
        val none = ShellTopBarOptions(menuDescription = "Menu", backDescription = "Back", onMenu = null)

        setupShell(topBar = value)
        settle()
        onNodeWithContentDescription("Menu").performClick()
        runOnIdle {
            assertEquals(1, clicks)
            assertEquals(listOf("Menu", "Menu"), listOf(literal, positional).map { it.menuDescription })
            assertNull(none.onMenu)
        }
    }
}
