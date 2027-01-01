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
import net.sigmabeta.sage.ui.navscaffold.ShellChrome
import net.sigmabeta.sage.ui.navscaffold.ShellNavItem
import net.sigmabeta.sage.ui.navscaffold.underShellBars
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

private const val LIST = "list"
private const val PAGE = "page"
private const val SEARCH = "search"

/** Moving between screens whose bars differ: each keeps its own place as the bars come and go. */
class SageTabShellBarsTest {
    private lateinit var navigator: ShellNavigator

    private object ListRoot : Screen {
        override val key = "list-root"

        @Composable
        override fun Content() = Box(Modifier.fillMaxSize().testTag(LIST))
    }

    /** A viewer: its page is under the bars, which it hides. */
    private object PageScreen : Screen {
        override val key = "page-screen"
        var barsHidden by mutableStateOf(false)

        @Composable
        override fun Content() {
            if (barsHidden) RequestShellChrome(ShellChrome(showTopBar = false, showNavBar = false))
            Box(Modifier.fillMaxSize()) { Box(Modifier.underShellBars().fillMaxSize().testTag(PAGE)) }
        }
    }

    private object SearchScreen : Screen, ShellChromeScreen {
        override val key = "search-screen"
        override val shellChrome = ShellChrome(showTopBar = false)

        @Composable
        override fun Content() = Box(Modifier.fillMaxSize().testTag(SEARCH))
    }

    private class HomeTab :
        ShellTab(
            navItem = ShellNavItem(key = "home", label = "Home", icon = { Box(Modifier.size(24.dp)) }),
            root = ListRoot,
        )

    private fun ComposeUiTest.showShell(widthClass: WidthClass) {
        PageScreen.barsHidden = false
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
        val window = onRoot().fetchSemanticsNode().boundsInRoot
        assertSlidesOnly(PAGE, window) { navigator.push(PageScreen) }
        assertEquals(window, place(PAGE))

        PageScreen.barsHidden = true
        waitForIdle()
        assertEquals(window, place(PAGE))
        assertSlidesOnly(PAGE, window) { navigator.pop() }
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

    private companion object {
        /** Longer than a slide. */
        const val FRAMES = 60
    }
}
