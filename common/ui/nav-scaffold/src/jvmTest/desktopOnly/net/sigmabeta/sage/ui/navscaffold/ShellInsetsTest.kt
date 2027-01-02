@file:OptIn(ExperimentalTestApi::class, InternalComposeUiApi::class)

package net.sigmabeta.sage.ui.navscaffold

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalPlatformWindowInsets
import androidx.compose.ui.platform.PlatformInsets
import androidx.compose.ui.platform.PlatformWindowInsets
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.toSize
import net.sigmabeta.sage.list.WidthClass
import net.sigmabeta.sage.ui.composables.LocalAnimationScale
import net.sigmabeta.sage.ui.composables.rememberTopBarScroll
import net.sigmabeta.sage.ui.list.LocalListSideInsets
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

private const val MESSAGE = "The screen turns off soon"
private const val TOP_BAR_TEXT = "top-bar-text"
private const val SCREEN = "screen"
private const val SCREEN_TEXT = "screen-text"
private const val PAGE = "page"
private const val PAGE_TEXT = "page-text"

/** What the scaffold does with the system's bars and cutouts, which are made up here: a desktop has none. */
class ShellInsetsTest {
    private var chrome by mutableStateOf(ShellChrome.Default)
    private var message by mutableStateOf<String?>(null)
    private var listSides = 0 to 0

    private class Insets(
        override val left: Int = 0,
        override val top: Int = 0,
        override val right: Int = 0,
        override val bottom: Int = 0,
    ) : PlatformInsets

    private class SystemBars(override val navigationBars: PlatformInsets) : PlatformWindowInsets {
        override val systemBars get() = navigationBars
    }

    /** One pixel is one dp. The texts pad the insets that are still left to them, as an app's do. */
    @Composable
    private fun Shell(widthClass: WidthClass, navigationBar: Insets, scale: Float = 1f) = CompositionLocalProvider(
        LocalPlatformWindowInsets provides SystemBars(navigationBar),
        LocalDensity provides Density(1f),
        LocalAnimationScale provides scale,
    ) {
        val snackbars = remember { SnackbarHostState() }
        LaunchedEffect(message) { message?.let { snackbars.showSnackbar(it, duration = SnackbarDuration.Indefinite) } }
        MaterialTheme {
            SageNavScaffold(
                navItems = listOf(ShellNavItem("home", "Home", icon = { Box(Modifier.size(24.dp)) })),
                selectedKey = "home",
                onSelect = {},
                widthClass = widthClass,
                chrome = chrome,
                topBarScroll = rememberTopBarScroll(),
                topBar = {
                    Box(Modifier.windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))) {
                        Box(Modifier.fillMaxWidth().height(64.dp).testTag(TOP_BAR_TEXT))
                    }
                },
                snackbarHostState = snackbars,
            ) {
                val sides = LocalListSideInsets.current
                val density = LocalDensity.current
                listSides = sides.getLeft(density, LayoutDirection.Ltr) to sides.getRight(density, LayoutDirection.Ltr)
                Box(Modifier.fillMaxSize().testTag(SCREEN).windowInsetsPadding(WindowInsets.navigationBars)) {
                    Box(Modifier.fillMaxSize().testTag(SCREEN_TEXT))
                }
                Box(Modifier.clearOfSystemBars().fillMaxSize().testTag(PAGE)) {
                    Box(Modifier.windowInsetsPadding(WindowInsets.safeDrawing).fillMaxSize().testTag(PAGE_TEXT))
                }
            }
        }
    }

    private fun SemanticsNode.place() = Rect(positionInRoot, size.toSize())

    private fun ComposeUiTest.place(tag: String): Rect = onNodeWithTag(tag).fetchSemanticsNode().place()

    private fun ComposeUiTest.snackbar(): Rect = onNodeWithText(MESSAGE).fetchSemanticsNode().place()

    private fun ComposeUiTest.window(): Rect = onRoot().fetchSemanticsNode().boundsInRoot

    private fun ComposeUiTest.change(to: ShellChrome) {
        chrome = to
        waitForIdle()
    }

    /** Runs [block] with no navigation bar, and with one at the bottom of the window. */
    private fun withAndWithoutNavigationBar(block: ComposeUiTest.(bar: Insets) -> Unit) =
        listOf(Insets(), Insets(bottom = BAR)).forEach { bar ->
            chrome = ShellChrome.Default
            message = null
            runComposeUiTest { block(bar) }
        }

    @Test
    fun `a snackbar shown once the bars have hidden is in the window`() = withAndWithoutNavigationBar { bar ->
        setContent { Shell(WidthClass.COMPACT, bar) }
        waitForIdle()
        change(HIDDEN)
        message = MESSAGE
        waitForIdle()

        val gap = window().bottom - bar.bottom - snackbar().bottom
        assertTrue(gap in 0f..MAX_GAP, "the snackbar is $gap above the bottom, navigation bar ${bar.bottom}")
    }

    @Test
    fun `a snackbar follows the bars out and back`() = withAndWithoutNavigationBar { bar ->
        setContent { Shell(WidthClass.COMPACT, bar) }
        message = MESSAGE
        waitForIdle()
        val above = snackbar().bottom
        val navBar = place(NAV_BAR_TAG)
        assertTrue(above <= navBar.top, "the snackbar is over the bottom bar")
        val travel = navBar.height - bar.bottom

        listOf(HIDDEN to above + travel, ShellChrome.Default to above).forEach { (next, end) ->
            val start = snackbar().bottom
            mainClock.autoAdvance = false
            chrome = next
            val frames = List(FRAMES) {
                mainClock.advanceTimeByFrame()
                snackbar().bottom
            }
            mainClock.autoAdvance = true
            waitForIdle()
            assertEquals(end, snackbar().bottom, 1f, "where the snackbar ends, bars: $next")
            (listOf(start) + frames + snackbar().bottom).zipWithNext().forEach { (a, b) ->
                assertTrue(abs(b - a) < travel / 3, "the snackbar jumped from $a to $b: $frames")
            }
        }
    }

    @Test
    fun `with animations off a snackbar takes one step with the bars`() = withAndWithoutNavigationBar { bar ->
        setContent { Shell(WidthClass.COMPACT, bar, scale = 0f) }
        message = MESSAGE
        waitForIdle()
        listOf(HIDDEN, ShellChrome.Default).forEach { next ->
            mainClock.autoAdvance = false
            chrome = next
            val frames = List(FRAMES) {
                mainClock.advanceTimeByFrame()
                snackbar().bottom
            }
            mainClock.autoAdvance = true
            waitForIdle()
            assertTrue(frames.distinct().size <= 2, "the snackbar took several steps: ${frames.distinct()}")
            assertTrue(snackbar().bottom <= window().bottom - bar.bottom)
        }
    }

    @Test
    fun `beside the rail a snackbar clears the rail and the navigation bar`() = runComposeUiTest {
        setContent { Shell(WidthClass.MEDIUM, Insets(right = SIDE, bottom = BAR)) }
        message = MESSAGE
        waitForIdle()
        val window = window()
        listOf(ShellChrome.Default, HIDDEN).forEach {
            val railEdge = if (it == HIDDEN) 0f else place(NAV_RAIL_TAG).right
            change(it)
            val snackbar = snackbar()
            assertTrue(snackbar.left >= railEdge, "$it: under the rail")
            assertTrue(snackbar.right <= window.right - SIDE, "$it: under the navigation bar at the side")
            val gap = window.bottom - BAR - snackbar.bottom
            assertTrue(gap in 0f..MAX_GAP, "$it: $gap above the navigation bar")
        }
    }

    @Test
    fun `the navigation bar is left to the screen only without a bottom bar over it`() = runComposeUiTest {
        setContent { Shell(WidthClass.COMPACT, Insets(bottom = BAR)) }
        waitForIdle()
        assertEquals(place(NAV_BAR_TAG).top, place(SCREEN).bottom, 1f)
        assertEquals(place(SCREEN).bottom, place(SCREEN_TEXT).bottom, 0.5f, "padded twice above the bottom bar")

        change(HIDDEN)
        assertEquals(window().bottom, place(SCREEN).bottom, 0.5f, "the screen is not edge to edge")
        assertEquals(window().bottom - BAR, place(SCREEN_TEXT).bottom, 0.5f, "the text is under the navigation bar")
    }

    @Test
    fun `beside the rail the navigation bar at the bottom is left to the screen`() = runComposeUiTest {
        setContent { Shell(WidthClass.MEDIUM, Insets(bottom = BAR)) }
        waitForIdle()
        assertEquals(window().bottom, place(SCREEN).bottom, 0.5f)
        assertEquals(window().bottom - BAR, place(SCREEN_TEXT).bottom, 0.5f)
    }

    @Test
    fun `the start inset is the rail's, or the screen's and the top bar's without one`() = runComposeUiTest {
        setContent { Shell(WidthClass.MEDIUM, Insets(left = SIDE)) }
        waitForIdle()
        val railEdge = place(NAV_RAIL_TAG).right
        listOf(SCREEN, SCREEN_TEXT, TOP_BAR_TEXT).forEach {
            assertEquals(railEdge, place(it).left, 0.5f, "$it: padded twice beside the rail")
        }

        change(ShellChrome(showNavBar = false))
        assertEquals(0f, place(SCREEN).left, 0.5f, "the screen is not edge to edge")
        listOf(SCREEN_TEXT, TOP_BAR_TEXT).forEach {
            assertEquals(SIDE.toFloat(), place(it).left, 0.5f, "$it: under the navigation bar")
        }
    }

    /** The sides of the window that [page] must leave free, in each frame that the bars take to go and come back. */
    private fun ComposeUiTest.assertPageClearOf(system: Insets) {
        listOf(HIDDEN, ShellChrome.Default).forEach { next ->
            mainClock.autoAdvance = false
            chrome = next
            repeat(FRAMES) {
                mainClock.advanceTimeByFrame()
                val page = place(PAGE)
                val rail = onAllNodesWithTag(NAV_RAIL_TAG).fetchSemanticsNodes().singleOrNull()?.place()?.right ?: 0f
                val bar = onAllNodesWithTag(NAV_BAR_TAG).fetchSemanticsNodes().singleOrNull()?.place()?.top
                assertEquals(maxOf(rail, system.left.toFloat()), page.left, 1f, "the page's left, frame $it")
                assertEquals(window().right - system.right, page.right, 1f, "the page's right, frame $it")
                val bottom = window().bottom - system.bottom
                assertEquals(minOf(bar ?: bottom, bottom), page.bottom, 1f, "the page's bottom, frame $it")
                assertEquals(page, place(PAGE_TEXT), "the insets are left to what is in the page, frame $it")
            }
            mainClock.autoAdvance = true
            waitForIdle()
        }
    }

    @Test
    fun `a page is clear of the system's bars that the shell's don't cover`() = listOf(
        WidthClass.MEDIUM to Insets(bottom = BAR),
        WidthClass.MEDIUM to Insets(left = SIDE, right = BAR),
        WidthClass.COMPACT to Insets(bottom = BAR),
        WidthClass.COMPACT to Insets(left = SIDE, right = BAR),
    ).forEach { (widthClass, system) ->
        chrome = ShellChrome.Default
        runComposeUiTest {
            setContent { Shell(widthClass, system) }
            waitForIdle()
            assertPageClearOf(system)
        }
    }

    @Test
    fun `a screen that is leaving keeps its place whatever the bars do`() = runComposeUiTest {
        var isLeaving by mutableStateOf(false)
        var system by mutableStateOf(Insets())
        setContent {
            CompositionLocalProvider(
                LocalPlatformWindowInsets provides SystemBars(system),
                LocalDensity provides Density(1f),
            ) {
                MaterialTheme {
                    SageNavScaffold(
                        navItems = listOf(ShellNavItem("home", "Home", icon = { Box(Modifier.size(24.dp)) })),
                        selectedKey = "home",
                        onSelect = {},
                        widthClass = WidthClass.MEDIUM,
                        chrome = chrome,
                        topBarScroll = rememberTopBarScroll(),
                        topBar = { Box(Modifier.fillMaxWidth().height(64.dp)) },
                        contentKeepsClear = false,
                    ) {
                        ShellScreenArea(chrome, isLeaving = isLeaving) {
                            Box(Modifier.clearOfSystemBars().fillMaxSize().testTag(PAGE))
                        }
                    }
                }
            }
        }
        change(HIDDEN)
        assertEquals(window(), place(PAGE))

        isLeaving = true
        waitForIdle()
        system = Insets(bottom = BAR)
        change(ShellChrome.Default)
        assertEquals(window(), place(PAGE), "the leaving page was resized")

        isLeaving = false
        waitForIdle()
        assertEquals(window().bottom - BAR, place(PAGE).bottom, 1f)
        assertEquals(place(NAV_RAIL_TAG).right, place(PAGE).left, 1f)
    }

    @Test
    fun `lists get both side insets but what the rail covers`() = runComposeUiTest {
        setContent { Shell(WidthClass.MEDIUM, Insets(left = SIDE, right = BAR)) }
        waitForIdle()
        assertEquals(0 to BAR, listSides, "beside the rail")
        change(ShellChrome(showNavBar = false))
        assertEquals(SIDE to BAR, listSides, "without the rail")
    }

    @Test
    fun `above a bottom bar lists get both side insets`() = runComposeUiTest {
        setContent { Shell(WidthClass.COMPACT, Insets(left = SIDE, right = BAR)) }
        waitForIdle()
        assertEquals(SIDE to BAR, listSides)
    }

    private companion object {
        val HIDDEN = ShellChrome(showTopBar = false, showNavBar = false)
        const val BAR = 48
        const val SIDE = 30

        /** The most there is between a snackbar's text and what the snackbar is above. */
        const val MAX_GAP = 40f

        /** Longer than the bars take. */
        const val FRAMES = 30
    }
}
