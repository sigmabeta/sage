package net.sigmabeta.sage.ui.tabshell

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.dp
import cafe.adriel.voyager.core.screen.Screen
import net.sigmabeta.sage.list.WidthClass
import net.sigmabeta.sage.ui.navscaffold.ShellNavItem
import net.sigmabeta.sage.webshell.BrowserHistoryBridge
import net.sigmabeta.sage.webshell.BrowserNavigation
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@OptIn(ExperimentalTestApi::class)
class SageTabShellSharedListPaneTest {
    private open class PlainPaneScreen(override val key: String) : Screen {
        @Composable
        override fun Content() {
            Box(Modifier.fillMaxSize().testTag("screen-$key"))
        }
    }

    private class SharedPaneScreen(
        key: String,
        override val listPaneKey: String,
    ) : PlainPaneScreen(key),
        SharedListPaneScreen

    private class TestTab(key: String, root: Screen) :
        ShellTab(
            navItem = ShellNavItem(key = key, label = "Tab $key", icon = { Box(Modifier.size(24.dp)) }),
            root = root,
        )

    private class Harness {
        var navigator: ShellNavigator? = null
    }

    private fun ComposeUiTest.showShell(
        widthClass: WidthClass,
        root: Screen,
        browser: BrowserNavigation<ShellTarget>? = null,
    ): Harness {
        val harness = Harness()
        val tabs = listOf(TestTab("home", root))
        val topBar = ShellTopBarOptions(
            menuDescription = "Menu",
            backDescription = "Back",
            onMenu = null,
            actions = {
                val current = LocalShellNavigator.current
                SideEffect { harness.navigator = current }
            },
        )
        setContent {
            MaterialTheme {
                CompositionLocalProvider(LocalShellBrowserNavigation provides browser) {
                    Box(Modifier.size(400.dp, 650.dp)) {
                        SageTabShell(tabs = tabs, widthClass = widthClass, topBar = topBar)
                    }
                }
            }
        }
        settle()
        return harness
    }

    private fun ComposeUiTest.bounds(tag: String): Rect =
        onAllNodesWithTag(tag).fetchSemanticsNodes().first().boundsInRoot

    private fun ComposeUiTest.frames(tag: String, frames: Int = FRAMES): List<Rect> {
        val result = mutableListOf<Rect>()
        repeat(frames) {
            mainClock.advanceTimeByFrame()
            val nodes = onAllNodesWithTag(tag).fetchSemanticsNodes()
            if (nodes.isNotEmpty()) result += nodes.first().boundsInRoot
        }
        return result
    }

    private fun ComposeUiTest.assertNoSlide(root: Screen, detail: Screen) {
        val harness = showShell(WidthClass.EXPANDED, root)
        val baseline = bounds("screen-${root.key}")
        mainClock.autoAdvance = false
        runOnIdle { harness.navigator!!.push(detail) }
        val arrived = frames("screen-${detail.key}")
        mainClock.autoAdvance = true
        settle()
        assertTrue(arrived.isNotEmpty())
        assertTrue(arrived.all { it == baseline }, "arriving frames moved: $arrived")
    }

    private fun ComposeUiTest.assertSlides(root: Screen, detail: Screen, widthClass: WidthClass) {
        val harness = showShell(widthClass, root)
        val baseline = bounds("screen-${root.key}")
        mainClock.autoAdvance = false
        runOnIdle { harness.navigator!!.push(detail) }
        val arrived = frames("screen-${detail.key}")
        mainClock.autoAdvance = true
        settle()
        assertTrue(arrived.any { it.left != baseline.left }, "arriving frames did not slide: $arrived")
    }

    @Test
    fun `a push between two screens with the same pane key does not slide at EXPANDED`() = runComposeUiTest {
        val root = SharedPaneScreen("root", "pane")
        val detail = SharedPaneScreen("detail", "pane")
        assertNoSlide(root, detail)
    }

    @Test
    fun `a pop between two screens with the same pane key does not slide at EXPANDED`() = runComposeUiTest {
        val root = SharedPaneScreen("root", "pane")
        val detail = SharedPaneScreen("detail", "pane")
        val harness = showShell(WidthClass.EXPANDED, root)
        val baseline = bounds("screen-${root.key}")
        runOnIdle { harness.navigator!!.push(detail) }
        settle()

        mainClock.autoAdvance = false
        runOnIdle { harness.navigator!!.back() }
        val returned = frames("screen-${root.key}")
        mainClock.autoAdvance = true
        settle()
        assertTrue(returned.isNotEmpty())
        assertTrue(returned.all { it == baseline }, "returning frames moved: $returned")
    }

    @Test
    fun `screens with different pane keys slide at EXPANDED`() = runComposeUiTest {
        assertSlides(
            SharedPaneScreen("root", "pane-a"),
            SharedPaneScreen("detail", "pane-b"),
            WidthClass.EXPANDED,
        )
    }

    @Test
    fun `a screen without a pane key slides against one that has it`() = runComposeUiTest {
        assertSlides(
            SharedPaneScreen("root", "pane"),
            PlainPaneScreen("detail"),
            WidthClass.EXPANDED,
        )
    }

    @Test
    fun `the same pane key slides below EXPANDED`() = runComposeUiTest {
        assertSlides(
            SharedPaneScreen("root", "pane"),
            SharedPaneScreen("detail", "pane"),
            WidthClass.COMPACT,
        )
    }

    @Test
    fun `the same pane key slides at MEDIUM`() = runComposeUiTest {
        assertSlides(
            SharedPaneScreen("root", "pane"),
            SharedPaneScreen("detail", "pane"),
            WidthClass.MEDIUM,
        )
    }

    @Test
    fun `browser Back and Forward between equal pane keys do not slide at EXPANDED`() = runComposeUiTest {
        val root = SharedPaneScreen("root", "pane")
        val detail = SharedPaneScreen("detail", "pane")
        val history = FakeBrowserHistory("/home")
        val bridge = BrowserHistoryBridge(
            history = history,
            stateTag = "pane-test",
            encode = { target ->
                val screen = target.screen
                if (screen == null) "/home" else "/home/${screen.key}"
            },
            decode = { url ->
                when (url) {
                    "/home" -> ShellTarget("home")
                    "/home/detail" -> ShellTarget("home", detail)
                    else -> null
                }
            },
            fallback = ShellTarget("home"),
        )
        val harness = showShell(WidthClass.EXPANDED, root, bridge)
        val rootBaseline = bounds("screen-${root.key}")
        runOnIdle { harness.navigator!!.push(detail) }
        settle()
        val detailBaseline = bounds("screen-${detail.key}")

        mainClock.autoAdvance = false
        runOnIdle {
            harness.navigator!!.back()
            history.settle()
        }
        val returned = frames("screen-${root.key}")
        runOnIdle { history.forward() }
        val forwarded = frames("screen-${detail.key}")
        mainClock.autoAdvance = true
        settle()

        assertTrue(returned.isNotEmpty())
        assertTrue(returned.all { it == rootBaseline }, "Back moved: $returned")
        assertTrue(forwarded.isNotEmpty())
        assertTrue(forwarded.all { it == detailBaseline }, "Forward moved: $forwarded")
        assertEquals("/home/detail", history.current.url)
    }

    private companion object {
        const val FRAMES = 30
    }
}
