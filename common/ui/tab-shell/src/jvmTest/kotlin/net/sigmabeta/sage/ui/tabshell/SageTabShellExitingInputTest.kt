package net.sigmabeta.sage.ui.tabshell

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.click
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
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
import kotlin.test.assertTrue

/** Presses on a screen, or a tab, that is already on its way out. */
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
            DisposableEffect(Unit) {
                composed += key
                onDispose { composed -= key }
            }
            Column(Modifier.fillMaxSize()) {
                // Large: a small control slides out from under the finger before it lifts.
                Text("Leave $key", Modifier.fillMaxWidth().height(200.dp).clickable { navigator.back() })
                Text(
                    "Send leave $key",
                    Modifier.fillMaxWidth().clickable { viewModel.leave { navigator.back() } },
                )
                Text("Count on $key", Modifier.clickable { taps += key })
            }
        }
    }

    /** Has no control of its own, so it cannot take a tap meant for the tab under it. */
    private class PlainRoot(override val key: String) : Screen {
        @Composable
        override fun Content() = Text("Root $key")
    }

    private class TestTab(key: String) :
        ShellTab(
            navItem = ShellNavItem(key = key, label = "Tab $key", icon = { Box(Modifier.size(24.dp)) }),
            root = PlainRoot(key),
        )

    private val taps = mutableListOf<String>()

    /** The keys of the tap screens composed now. */
    private val composed = mutableSetOf<String>()
    private var outerBacks = 0
    private lateinit var navigator: ShellNavigator

    private fun ComposeUiTest.setupShell() {
        val tabs = listOf(TestTab("home"), TestTab("other"))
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
                    onOuterBack = { outerBacks++ },
                )
            }
        }
        settle()
    }

    private fun ComposeUiTest.setupStack() {
        setupShell()
        listOf("one", "two").forEach {
            runOnIdle { navigator.push(TapScreen(it)) }
            settle()
        }
    }

    /** Presses [button] on screen two, then presses the same spot again while that screen slides out. */
    private fun `tapping twice pops one screen`(button: String) = runComposeUiTest {
        setupStack()
        val spot = onNodeWithText("$button two").fetchSemanticsNode().boundsInRoot.center
        mainClock.autoAdvance = false
        onRoot().performTouchInput { click(spot) }
        mainClock.advanceTimeBy(EARLY_SLIDE_MS)
        assertTrue("two" in composed, "still slides out")
        onRoot().performTouchInput { click(spot) }
        mainClock.autoAdvance = true
        settle()

        onNodeWithText("Leave one").assertIsDisplayed()
    }

    @Test
    fun `tapping a screen's own back button twice pops one screen`() = `tapping twice pops one screen`("Leave")

    @Test
    fun `tapping back through a view model twice pops one screen`() = `tapping twice pops one screen`("Send leave")

    /** Opens a detail on the other tab, presses Home, and stops while both tabs are composed. */
    private fun ComposeUiTest.leaveDetailMidSwitch(): Offset {
        setupShell()
        runOnIdle { navigator.selectTab("other") }
        settle()
        runOnIdle { navigator.push(TapScreen("detail")) }
        settle()
        val backButton = onNodeWithText("Leave detail").fetchSemanticsNode().boundsInRoot.center
        mainClock.autoAdvance = false
        runOnIdle { navigator.selectTab("home") }
        mainClock.advanceTimeBy(EARLY_SLIDE_MS)
        assertTrue("detail" in composed, "the outgoing tab is still composed")
        return backButton
    }

    @Test
    fun `tapping back on a tab that is being left does not leave the app`() = runComposeUiTest {
        val backButton = leaveDetailMidSwitch()
        onRoot().performTouchInput { click(backButton) }
        mainClock.autoAdvance = true
        settle()

        onNodeWithText("Root home").assertIsDisplayed()
        assertEquals(0, outerBacks)
    }

    @Test
    fun `a tab brought back while it was being left takes taps again`() = runComposeUiTest {
        val backButton = leaveDetailMidSwitch()
        runOnIdle { navigator.selectTab("other") }
        mainClock.autoAdvance = true
        settle()

        onRoot().performTouchInput { click(backButton) }
        settle()
        onNodeWithText("Root other").assertIsDisplayed()
        assertEquals(0, outerBacks)
    }

    /** The outgoing tab slides down, towards the nav bar, and must not take the bar's taps with it. */
    @Test
    fun `the nav bar takes taps for as long as a tab is being left`() {
        listOf(0L, 50L, 100L, 150L).forEach { later ->
            runComposeUiTest {
                leaveDetailMidSwitch()
                mainClock.advanceTimeBy(later)
                assertTrue("detail" in composed, "still slides out after $later ms more")
                navItem("Tab other").performTouchInput { click() }
                mainClock.autoAdvance = true
                settle()

                onNodeWithText("Leave detail").assertIsDisplayed()
                assertEquals(0, outerBacks)
            }
            composed.clear()
        }
    }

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
