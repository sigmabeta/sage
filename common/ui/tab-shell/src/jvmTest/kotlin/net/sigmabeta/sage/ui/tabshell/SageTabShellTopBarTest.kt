package net.sigmabeta.sage.ui.tabshell

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.dp
import cafe.adriel.voyager.core.screen.Screen
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import net.sigmabeta.sage.list.WidthClass
import net.sigmabeta.sage.ui.navscaffold.ShellNavItem
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The top bar above a screen that has just opened, while the list of the one before it still scrolls. */
@OptIn(ExperimentalTestApi::class)
class SageTabShellTopBarTest {
    private inner class ListScreen(override val key: String) : Screen {
        @Composable
        override fun Content() {
            val scope = rememberCoroutineScope()
            SideEffect { listScope = scope }
            DisposableEffect(Unit) {
                composed += key
                onDispose { composed -= key }
            }
            LazyColumn(Modifier.fillMaxSize().testTag("list $key")) {
                items(ROWS) { row ->
                    val modifier = if (row == LOW_ROW) Modifier.bringIntoViewRequester(lowRow) else Modifier
                    Text("$key row $row", modifier.fillMaxWidth().height(100.dp))
                }
            }
        }
    }

    private class PlainScreen(override val key: String) : Screen {
        @Composable
        override fun Content() = Text("Plain $key")
    }

    private class TestTab(key: String, root: Screen) :
        ShellTab(
            navItem = ShellNavItem(key = key, label = "Tab $key", icon = { Box(Modifier.size(24.dp)) }),
            root = root,
        )

    private val composed = mutableSetOf<String>()
    private val lowRow = BringIntoViewRequester()
    private lateinit var listScope: CoroutineScope
    private lateinit var navigator: ShellNavigator

    private fun ComposeUiTest.showShell() {
        val tabs = listOf(TestTab("home", ListScreen("home")), TestTab("other", PlainScreen("other")))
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
                Box(Modifier.size(400.dp, 650.dp)) {
                    SageTabShell(tabs = tabs, widthClass = WidthClass.COMPACT, topBar = topBar)
                }
            }
        }
        settle()
    }

    private fun ComposeUiTest.barHeight(): Float =
        onNodeWithTag(SHELL_TOP_BAR_TAG).fetchSemanticsNode().boundsInRoot.height

    /** Flings the list on [screen] and then, while it still moves, runs [navigate]. Returns once all is still. */
    private fun ComposeUiTest.navigateMidFling(screen: String, navigate: () -> Unit) {
        mainClock.autoAdvance = false
        onNodeWithTag("list $screen").performTouchInput { swipeUp(durationMillis = 50) }
        mainClock.advanceTimeByFrame()
        runOnUiThread(navigate)
        mainClock.advanceTimeBy(100)
        assertTrue(screen in composed, "$screen still slides out")
        mainClock.autoAdvance = true
        settle()
    }

    @Test
    fun `a screen opened while the list below it flings has its top bar`() = runComposeUiTest {
        showShell()
        val full = barHeight()
        navigateMidFling("home") { navigator.push(PlainScreen("detail")) }
        onNodeWithText("Plain detail").assertIsDisplayed()
        assertEquals(full, barHeight())
    }

    @Test
    fun `a screen opened while a low row below it scrolls into view has its top bar`() = runComposeUiTest {
        showShell()
        val full = barHeight()
        mainClock.autoAdvance = false
        runOnUiThread {
            navigator.push(PlainScreen("detail"))
            listScope.launch { lowRow.bringIntoView() }
        }
        mainClock.autoAdvance = true
        settle()
        onNodeWithText("Plain detail").assertIsDisplayed()
        assertEquals(full, barHeight())
    }

    @Test
    fun `a screen returned to while the list above it flings has its top bar`() = runComposeUiTest {
        showShell()
        val full = barHeight()
        runOnIdle { navigator.push(ListScreen("detail")) }
        settle()
        navigateMidFling("detail") { navigator.back() }
        onNodeWithText("home row 0").assertIsDisplayed()
        assertEquals(full, barHeight())
    }

    @Test
    fun `a tab opened while the list of the tab before it flings has its top bar`() = runComposeUiTest {
        showShell()
        val full = barHeight()
        navigateMidFling("home") { navigator.selectTab("other") }
        onNodeWithText("Plain other").assertIsDisplayed()
        assertEquals(full, barHeight())
    }

    @Test
    fun `the list of a screen that has arrived collapses the top bar`() = runComposeUiTest {
        showShell()
        val full = barHeight()
        runOnIdle { navigator.push(ListScreen("detail")) }
        settle()
        onNodeWithTag("list detail").performTouchInput { swipeUp() }
        settle()
        assertTrue(barHeight() < full / 2, "the bar is ${barHeight()} of $full high")
    }

    private companion object {
        const val ROWS = 200

        /** Composed when the list is at its top, and partly below the window. */
        const val LOW_ROW = 5
    }
}
