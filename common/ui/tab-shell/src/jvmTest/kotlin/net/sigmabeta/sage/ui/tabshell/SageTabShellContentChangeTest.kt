package net.sigmabeta.sage.ui.tabshell

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.dp
import cafe.adriel.voyager.core.screen.Screen
import net.sigmabeta.sage.list.WidthClass
import net.sigmabeta.sage.ui.composables.LocalAnimationScale
import net.sigmabeta.sage.ui.navscaffold.ShellNavItem
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The top bar above a screen that replaces its content in place, through [ReExpandShellTopBarOnChange]. */
@OptIn(ExperimentalTestApi::class)
class SageTabShellContentChangeTest {
    /** All of them show the same list pane, so the shell leaves the bar alone as one replaces another. */
    private inner class ContentScreen(override val key: String) :
        Screen,
        SharedListPaneScreen {
        override val listPaneKey: String = "pane"

        /** What this screen shows now. */
        var shown by mutableStateOf("first")

        @Composable
        override fun Content() {
            ReExpandShellTopBarOnChange(shown)
            LazyColumn(Modifier.fillMaxSize().testTag("list $key")) {
                items(ROWS) { row -> Text("$key $shown $row $unrelated", Modifier.fillMaxWidth().height(100.dp)) }
            }
        }
    }

    private class TestTab(root: Screen) :
        ShellTab(
            navItem = ShellNavItem(key = "home", label = "Home", icon = { Box(Modifier.size(24.dp)) }),
            root = root,
        )

    private val root = ContentScreen("root")
    private val detail = ContentScreen("detail")
    private var unrelated by mutableStateOf(0)
    private var scale by mutableStateOf(1f)
    private lateinit var navigator: ShellNavigator

    private fun ComposeUiTest.showShell() {
        val tabs = listOf(TestTab(root))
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
            CompositionLocalProvider(LocalAnimationScale provides scale) {
                MaterialTheme { SageTabShell(tabs = tabs, widthClass = WidthClass.EXPANDED, topBar = topBar) }
            }
        }
        settle()
    }

    private fun ComposeUiTest.barHeight(): Float =
        onNodeWithTag(SHELL_TOP_BAR_TAG).fetchSemanticsNode().boundsInRoot.height

    /** Shows the shell with its bar scrolled away and the clock stopped. Returns the bar's full height. */
    private fun ComposeUiTest.showCollapsed(): Float {
        showShell()
        val full = barHeight()
        onNodeWithTag("list root").performTouchInput { swipeUp() }
        settle()
        assertEquals(0f, barHeight(), "the swipe should collapse the bar")
        mainClock.autoAdvance = false
        return full
    }

    private fun ComposeUiTest.assertPartlyOpen(full: Float): Float {
        val height = barHeight()
        assertTrue(height > 0f && height < full, "not on its way: $height of $full")
        return height
    }

    @Test
    fun `new content brings the bar back over time, and the same content leaves it`() = runComposeUiTest {
        val full = showCollapsed()
        unrelated++
        settle()
        assertEquals(0f, barHeight(), "the content is the same")

        root.shown = "second"
        mainClock.advanceTimeBy(PARTWAY_MS)
        assertPartlyOpen(full)
        settle()
        assertEquals(full, barHeight())
    }

    @Test
    fun `content that changes back while the bar opens still ends with all of it`() = runComposeUiTest {
        val full = showCollapsed()
        root.shown = "second"
        mainClock.advanceTimeBy(PARTWAY_MS)
        val before = assertPartlyOpen(full)

        root.shown = "first"
        mainClock.advanceTimeByFrame()
        mainClock.advanceTimeByFrame()
        assertTrue(barHeight() >= before, "it jumped back from $before to ${barHeight()}")
        settle()
        assertEquals(full, barHeight())
    }

    @Test
    fun `a screen left while it opens the bar still ends with all of it`() = runComposeUiTest {
        val full = showCollapsed()
        root.shown = "second"
        mainClock.advanceTimeBy(PARTWAY_MS)
        assertPartlyOpen(full)

        runOnUiThread { navigator.push(detail) }
        settle()
        onNodeWithTag("list root").assertDoesNotExist()
        assertEquals(full, barHeight())
    }

    @Test
    fun `a screen that opens leaves the bar to the shell`() = runComposeUiTest {
        showCollapsed()
        runOnUiThread { navigator.push(detail) }
        settle()
        onNodeWithTag("list detail").assertExists()
        assertEquals(0f, barHeight(), "a shared pane swap leaves the bar")
    }

    @Test
    fun `a screen on its way out leaves the bar`() = runComposeUiTest {
        showCollapsed()
        runOnUiThread {
            navigator.push(detail)
            root.shown = "second"
        }
        mainClock.advanceTimeByFrame()
        onNodeWithTag("list root").assertExists("the leaving screen is still composed")
        settle()
        assertEquals(0f, barHeight())
    }

    @Test
    fun `the bar takes the time the animation scale gives it`() {
        fun openAfter(animationScale: Float, millis: Long): Float {
            var open = 0f
            runComposeUiTest {
                scale = animationScale
                root.shown = "first"
                val full = showCollapsed()
                root.shown = "second"
                mainClock.advanceTimeBy(millis)
                open = barHeight() / full
            }
            return open
        }
        assertEquals(1f, openAfter(animationScale = 0f, millis = 64), "it snaps with animations off")
        val normal = openAfter(animationScale = 1f, millis = PARTWAY_MS)
        val slow = openAfter(animationScale = 4f, millis = PARTWAY_MS)
        assertTrue(slow > 0f && slow < normal, "four times slower: $slow, normal: $normal")
    }

    private companion object {
        const val ROWS = 200

        /** Long enough for the bar to have moved, and too short for it to be open. */
        const val PARTWAY_MS = 100L
    }
}
