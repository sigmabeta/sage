package net.sigmabeta.sage.ui.tabshell

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.dp
import cafe.adriel.voyager.core.screen.Screen
import kotlinx.coroutines.flow.MutableSharedFlow
import net.sigmabeta.sage.list.WidthClass
import net.sigmabeta.sage.ui.navscaffold.ShellNavItem
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** What only the desktop has: the window's back keys, and keyboard focus while the pointer is in use. */
@OptIn(ExperimentalTestApi::class)
class SageTabShellDesktopTest {
    private class BackScreen(override val key: String) : Screen {
        @Composable
        override fun Content() {
            val navigator = LocalShellNavigator.current
            Text("Leave $key", Modifier.clickable { navigator.back() })
        }
    }

    private class TestTab(key: String) :
        ShellTab(
            navItem = ShellNavItem(key = key, label = "Tab $key", icon = { Box(Modifier.size(24.dp)) }),
            root = BackScreen(key),
        )

    private lateinit var navigator: ShellNavigator
    private var outerBacks = 0

    private fun ComposeUiTest.setupShell(platformBack: ShellPlatformBack) {
        val tabs = listOf(TestTab("home"), TestTab("browse"))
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
                CompositionLocalProvider(LocalShellPlatformBack provides platformBack) {
                    SageTabShell(
                        tabs = tabs,
                        widthClass = WidthClass.COMPACT,
                        topBar = topBar,
                        onOuterBack = { outerBacks++ },
                    )
                }
            }
        }
        settle()
    }

    @Test
    fun `desktop backKeys emission runs the back policy`() = runComposeUiTest {
        val backKeys = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
        setupShell(DesktopShellPlatformBack(backKeys))

        runOnIdle { assertTrue(backKeys.tryEmit(Unit)) }
        settle()
        runOnIdle { assertEquals(1, outerBacks) }

        runOnIdle { navigator.push(BackScreen("detail")) }
        settle()
        runOnIdle { assertTrue(backKeys.tryEmit(Unit)) }
        settle()
        onNodeWithText("Leave home").assertIsDisplayed()
        onNodeWithText("Leave detail").assertDoesNotExist()

        runOnIdle { navigator.selectTab("browse") }
        settle()
        runOnIdle { assertTrue(backKeys.tryEmit(Unit)) }
        settle()
        onNodeWithText("Leave home").assertIsDisplayed()
        runOnIdle {
            assertEquals("home", navigator.route.tabKey)
            assertEquals(1, outerBacks)
        }
    }

    @Test
    fun `pressing Enter twice on a screen's own back button pops one screen`() = runComposeUiTest {
        setupShell(RecordingPlatformBack())
        listOf("one", "two").forEach {
            runOnIdle { navigator.push(BackScreen(it)) }
            settle()
        }
        onNodeWithText("Leave two").requestFocus()

        mainClock.autoAdvance = false
        onRoot().performKeyInput { pressKey(Key.Enter) }
        mainClock.advanceTimeBy(EARLY_SLIDE_MS)
        onRoot().performKeyInput { pressKey(Key.Enter) }
        mainClock.autoAdvance = true
        settle()

        onNodeWithText("Leave one").assertIsDisplayed()
    }
}

private const val EARLY_SLIDE_MS = 48L
