package net.sigmabeta.sage.ui.tabshell

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.click
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import cafe.adriel.voyager.core.screen.Screen
import kotlinx.coroutines.isActive
import net.sigmabeta.sage.list.WidthClass
import net.sigmabeta.sage.ui.navscaffold.ShellNavItem
import kotlin.test.Test
import kotlin.test.assertEquals

/** Taps on a screen that is already sliding out. */
@OptIn(ExperimentalTestApi::class)
class SageTabShellExitingInputTest {
    /** Drops events once it is cleared, as `ListViewModel` does. */
    private class LeavingViewModel : ViewModel() {
        fun leave(back: () -> Unit) {
            if (viewModelScope.isActive) back()
        }
    }

    private inner class TapScreen(override val key: String) : Screen {
        @Composable
        override fun Content() {
            val navigator = LocalShellNavigator.current
            val viewModel = viewModel { LeavingViewModel() }
            Column(Modifier.fillMaxSize()) {
                // As wide as a row: a narrow control slides out from under the finger before it lifts.
                Text("Leave $key", Modifier.fillMaxWidth().clickable { navigator.back() })
                Text(
                    "Send leave $key",
                    Modifier.fillMaxWidth().clickable { viewModel.leave { navigator.back() } },
                )
                Text("Count on $key", Modifier.clickable { taps += key })
            }
        }
    }

    private inner class TestTab(key: String) :
        ShellTab(
            navItem = ShellNavItem(key = key, label = "Tab $key", icon = { Box(Modifier.size(24.dp)) }),
            root = TapScreen(key),
        )

    private val taps = mutableListOf<String>()
    private lateinit var navigator: ShellNavigator

    private fun ComposeUiTest.setupStack() {
        val tabs = listOf(TestTab("home"))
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
            MaterialTheme { SageTabShell(tabs = tabs, widthClass = WidthClass.COMPACT, topBar = topBar) }
        }
        settle()
        listOf("one", "two").forEach {
            runOnIdle { navigator.push(TapScreen(it)) }
            settle()
        }
    }

    private fun `tapping twice pops one screen`(button: String) = runComposeUiTest {
        setupStack()
        mainClock.autoAdvance = false
        onNodeWithText("$button two").performTouchInput { click() }
        mainClock.advanceTimeBy(EARLY_SLIDE_MS)
        onNodeWithText("$button two").assertIsDisplayed().performTouchInput { click() }
        mainClock.autoAdvance = true
        settle()

        onNodeWithText("Leave one").assertIsDisplayed()
    }

    @Test
    fun `tapping a screen's own back button twice pops one screen`() = `tapping twice pops one screen`("Leave")

    @Test
    fun `tapping back through a view model twice pops one screen`() = `tapping twice pops one screen`("Send leave")

    @Test
    fun `a screen pushed again while its pop still slides takes taps`() = runComposeUiTest {
        setupStack()
        mainClock.autoAdvance = false
        runOnIdle { navigator.back() }
        mainClock.advanceTimeBy(EARLY_SLIDE_MS)
        runOnIdle { navigator.push(TapScreen("two")) }
        mainClock.autoAdvance = true
        settle()
        onNodeWithText("Count on two").performTouchInput { click() }
        settle()
        assertEquals(listOf("two"), taps)
    }
}

private const val EARLY_SLIDE_MS = 48L
