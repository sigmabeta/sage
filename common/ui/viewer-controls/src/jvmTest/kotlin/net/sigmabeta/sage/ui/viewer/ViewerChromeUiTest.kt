@file:OptIn(ExperimentalTestApi::class)

package net.sigmabeta.sage.ui.viewer

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.click
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import cafe.adriel.voyager.core.screen.Screen
import net.sigmabeta.sage.appcomm.SageAction
import net.sigmabeta.sage.appcomm.SageEvent
import net.sigmabeta.sage.list.WidthClass
import net.sigmabeta.sage.ui.navscaffold.NAV_BAR_TAG
import net.sigmabeta.sage.ui.navscaffold.ShellNavItem
import net.sigmabeta.sage.ui.tabshell.LocalShellNavigator
import net.sigmabeta.sage.ui.tabshell.SageTabShell
import net.sigmabeta.sage.ui.tabshell.ShellNavigator
import net.sigmabeta.sage.ui.tabshell.ShellTab
import net.sigmabeta.sage.ui.tabshell.ShellTopBarOptions
import kotlin.test.Test
import kotlin.test.assertEquals

/** The viewer as a screen of the real tab shell, whose bars it hides and brings back. */
class ViewerChromeUiTest {
    private val viewer = TestViewer()
    private lateinit var navigator: ShellNavigator

    private object HomeRoot : Screen {
        override val key = "home-root"

        @Composable
        override fun Content() = Text("Home root")
    }

    private class ViewerScreen(private val viewer: TestViewer) : Screen {
        override val key = "viewer"

        @Composable
        override fun Content() {
            val barsVisible by viewer.bars.visible.collectAsState()
            ViewerChrome(visible = barsVisible)
            ViewerSurface(viewer, Modifier.testTag(VIEWPORT)) { TestStrip(StripKind.ONE_DOCUMENT, viewer) }
        }
    }

    private class HomeTab :
        ShellTab(
            navItem = ShellNavItem(key = "home", label = "Home", icon = { Box(Modifier.size(24.dp)) }),
            root = HomeRoot,
        )

    private fun ComposeUiTest.openViewer() {
        val tabs = listOf(HomeTab())
        val topBar = ShellTopBarOptions(
            menuDescription = "Menu",
            backDescription = "Back",
            onMenu = null,
            actions = {
                val current = LocalShellNavigator.current
                SideEffect { navigator = current }
            },
        )
        setContent {
            MaterialTheme {
                SageTabShell(
                    tabs = tabs,
                    widthClass = WidthClass.COMPACT,
                    topBar = topBar,
                    onRouteChanged = { target ->
                        viewer.bus.sendEvent(SageEvent.NavigateSuccessTo(target.screen?.key ?: "home"))
                    },
                )
            }
        }
        waitForIdle()
        runOnIdle { navigator.push(ViewerScreen(viewer)) }
        settle()
        runOnIdle { viewer.sendAction(SageAction.Resume) }
    }

    private fun ComposeUiTest.settle() {
        mainClock.advanceTimeBy(1_500)
        waitForIdle()
    }

    private fun ComposeUiTest.assertBarsShown(shown: Boolean, message: String) {
        settle()
        assertEquals(if (shown) 1 else 0, onAllNodesWithTag(NAV_BAR_TAG).fetchSemanticsNodes().size, message)
    }

    @Test
    fun `the shell's bars hide by themselves and a tap brings them back`() = runComposeUiTest {
        openViewer()
        assertBarsShown(true, "the bars should show when the viewer opens")
        viewer.pass(this, 1_501)
        assertBarsShown(false, "the bars should have hidden")

        onNodeWithTag(VIEWPORT).performTouchInput { click() }
        assertBarsShown(true, "a tap should bring the bars back")
        viewer.pass(this, 1_501)
        assertBarsShown(false, "the bars should have hidden again")
    }

    @Test
    fun `the screen under a closed viewer keeps its bars`() = runComposeUiTest {
        openViewer()
        viewer.pass(this, 1_501)
        assertBarsShown(false, "the bars should have hidden")

        runOnIdle { navigator.pop() }
        assertBarsShown(true, "closing the viewer should bring the bars back")
        viewer.pass(this, 5_000)
        assertBarsShown(true, "the closed viewer hid the bars")
    }
}
