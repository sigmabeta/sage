@file:OptIn(ExperimentalTestApi::class)

package net.sigmabeta.sage.ui.tabshell

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.toSize
import cafe.adriel.voyager.core.screen.Screen
import net.sigmabeta.sage.list.WidthClass
import net.sigmabeta.sage.ui.navscaffold.NAV_RAIL_TAG
import net.sigmabeta.sage.ui.navscaffold.ShellChrome
import net.sigmabeta.sage.ui.navscaffold.ShellNavItem
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

private const val LIST = "list"
private const val PAGE = "page"
private const val SEARCH = "search"
private const val TOP_BAR = "sage-tab-shell-top-bar"

/** Moving between screens whose bars differ: each keeps its own place as the bars come and go. */
class SageTabShellBarsTest {
    private lateinit var navigator: ShellNavigator

    private object ListRoot : Screen {
        override val key = "list-root"

        @Composable
        override fun Content() = Box(Modifier.fillMaxSize().testTag(LIST))
    }

    /** A viewer, which hides the bars. */
    private object PageScreen : Screen {
        override val key = "page-screen"
        var barsHidden by mutableStateOf(false)

        @Composable
        override fun Content() {
            if (barsHidden) RequestShellChrome(ShellChrome(showTopBar = false, showNavBar = false))
            Box(Modifier.fillMaxSize().testTag(PAGE))
        }
    }

    private object SearchScreen : Screen, ShellChromeScreen {
        override val key = "search-screen"
        override val shellChrome = ShellChrome(showTopBar = false)

        @Composable
        override fun Content() = Box(Modifier.fillMaxSize().testTag(SEARCH))
    }

    /** Two screens that show the same list pane when wide, the second without some bars. */
    private class PaneScreen(override val key: String, override val shellChrome: ShellChrome?) :
        Screen,
        SharedListPaneScreen,
        ShellChromeScreen {
        override val listPaneKey = "pane"

        @Composable
        override fun Content() = Box(Modifier.fillMaxSize().testTag(key))
    }

    private class HomeTab(root: Screen) :
        ShellTab(
            navItem = ShellNavItem(key = "home", label = "Home", icon = { Box(Modifier.size(24.dp)) }),
            root = root,
        )

    private fun ComposeUiTest.showShell(widthClass: WidthClass, root: Screen = ListRoot) {
        PageScreen.barsHidden = false
        val tabs = listOf(HomeTab(root))
        val topBar = ShellTopBarOptions(
            menuDescription = "Menu",
            backDescription = "Back",
            onMenu = null,
            actions = {
                val current = LocalShellNavigator.current
                SideEffect { navigator = current }
            },
        )
        setContent { MaterialTheme { SageTabShell(tabs = tabs, widthClass = widthClass, topBar = topBar) } }
        waitForIdle()
    }

    private fun ComposeUiTest.place(tag: String): Rect? = onAllNodesWithTag(tag).fetchSemanticsNodes()
        .singleOrNull()
        ?.let { Rect(it.positionInRoot, it.size.toSize()) }

    private fun ComposeUiTest.assertSlidesOnly(tag: String, expected: Rect, move: () -> Unit) {
        mainClock.autoAdvance = false
        runOnUiThread(move)
        var seen = 0
        repeat(FRAMES) {
            mainClock.advanceTimeByFrame()
            val place = place(tag) ?: return@repeat
            seen++
            assertEquals(expected.size, place.size, "$tag was resized in frame $it")
            assertEquals(expected.top, place.top, "$tag moved up or down in frame $it")
        }
        mainClock.autoAdvance = true
        waitForIdle()
        assertTrue(seen > 1, "$tag was never seen")
    }

    private fun overWidths(block: ComposeUiTest.(WidthClass) -> Unit) =
        listOf(WidthClass.COMPACT, WidthClass.EXPANDED).forEach { runComposeUiTest { block(it) } }

    @Test
    fun `a screen only slides as a viewer opens over it and as it closes with its bars hidden`() = overWidths {
        showShell(it)
        val list = checkNotNull(place(LIST))
        assertSlidesOnly(LIST, list) { navigator.push(PageScreen) }

        PageScreen.barsHidden = true
        waitForIdle()
        assertSlidesOnly(LIST, list) { navigator.pop() }
        assertEquals(list, place(LIST))
    }

    @Test
    fun `a viewer's page only slides as it opens and as it closes`() = overWidths {
        showShell(it)
        val list = checkNotNull(place(LIST))
        val window = onRoot().fetchSemanticsNode().boundsInRoot
        assertSlidesOnly(PAGE, list) { navigator.push(PageScreen) }
        assertEquals(list, place(PAGE))

        PageScreen.barsHidden = true
        waitForIdle()
        assertEquals(window, place(PAGE))
        // An app shows its bars again as the route changes, while the viewer is still on its way out.
        assertSlidesOnly(PAGE, window) {
            navigator.pop()
            PageScreen.barsHidden = false
        }
    }

    @Test
    fun `screens with and without a top bar each keep their own place`() = overWidths {
        showShell(it)
        val list = checkNotNull(place(LIST))
        assertSlidesOnly(LIST, list) { navigator.push(SearchScreen) }

        val search = checkNotNull(place(SEARCH))
        assertEquals(0f, search.top, "the search screen has no top bar to clear")
        assertSlidesOnly(SEARCH, search) { navigator.pop() }
    }

    /** The edges that the bars leave the top screen, whichever of [PaneScreen]'s two it is. */
    private fun ComposeUiTest.assertPaneStaysAtTheBars(next: String, move: () -> Unit) {
        mainClock.autoAdvance = false
        runOnUiThread(move)
        var seen = 0
        repeat(FRAMES) {
            mainClock.advanceTimeByFrame()
            val pane = place(next) ?: return@repeat
            seen++
            assertEquals(place(TOP_BAR)?.bottom ?: 0f, pane.top, 1f, "$next is not at the top bar in frame $it")
            assertEquals(place(NAV_RAIL_TAG)?.right ?: 0f, pane.left, 1f, "$next is not at the rail in frame $it")
        }
        mainClock.autoAdvance = true
        waitForIdle()
        assertTrue(seen > FRAMES / 2, "$next was hardly seen")
    }

    @Test
    fun `a list pane two screens share stays at the bars as they come and go`() = listOf(
        ShellChrome(showTopBar = false),
        ShellChrome(showNavBar = false),
        ShellChrome(showTopBar = false, showNavBar = false),
        null,
    ).forEach { chrome ->
        runComposeUiTest {
            showShell(WidthClass.EXPANDED, root = PaneScreen(LIST, shellChrome = null))
            assertPaneStaysAtTheBars(SEARCH) { navigator.push(PaneScreen(SEARCH, chrome)) }
            assertPaneStaysAtTheBars(LIST) { navigator.pop() }
        }
    }

    private companion object {
        /** Longer than a slide. */
        const val FRAMES = 60
    }
}
