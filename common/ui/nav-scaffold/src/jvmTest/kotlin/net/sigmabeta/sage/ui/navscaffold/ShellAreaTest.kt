@file:OptIn(ExperimentalTestApi::class)

package net.sigmabeta.sage.ui.navscaffold

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Recomposer
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.click
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.toSize
import net.sigmabeta.sage.list.WidthClass
import net.sigmabeta.sage.ui.composables.LocalAnimationScale
import net.sigmabeta.sage.ui.composables.rememberTopBarScroll
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

private const val TOP_BAR = "top-bar"
private const val SCREEN = "screen"
private const val PAGE = "page"

/** How the scaffold's bars come and go, frame by frame, and the content beside them. */
class ShellAreaTest {
    private var chrome by mutableStateOf(ShellChrome.Default)
    private var pageTaps = 0

    /** The bars of the system that a device has, and the desktop doesn't. */
    private var system = WindowInsets()

    /** [SCREEN] fills what the bars leave, and [PAGE] fills it. */
    @Composable
    private fun Shell(widthClass: WidthClass, scale: Float = 1f) = CompositionLocalProvider(
        LocalAnimationScale provides scale,
    ) {
        val insets = WindowInsets.systemBars
        SideEffect { system = insets }
        MaterialTheme {
            SageNavScaffold(
                navItems = listOf(ShellNavItem("home", "Home", icon = { Box(Modifier.size(24.dp)) })),
                selectedKey = "home",
                onSelect = {},
                widthClass = widthClass,
                chrome = chrome,
                topBarScroll = rememberTopBarScroll(),
                topBar = { Box(Modifier.fillMaxWidth().height(64.dp).testTag(TOP_BAR)) },
            ) {
                Box(Modifier.fillMaxSize().testTag(SCREEN)) {
                    Box(Modifier.clearOfSystemBars().fillMaxSize().testTag(PAGE).clickable { pageTaps++ })
                }
            }
        }
    }

    /** Where [tag] is, whether or not it is in the window. Null when it isn't there. */
    private fun ComposeUiTest.place(tag: String): Rect? = onAllNodesWithTag(tag).fetchSemanticsNodes()
        .singleOrNull()
        ?.let { Rect(it.positionInRoot, it.size.toSize()) }

    /** What the bars leave free of the window now. */
    private fun ComposeUiTest.besideBars(): Rect {
        val window = window()
        val bottom = window.bottom - system.getBottom(density)
        return Rect(
            left = maxOf(place(NAV_RAIL_TAG)?.right ?: 0f, system.getLeft(density, LayoutDirection.Ltr).toFloat()),
            top = maxOf(place(TOP_BAR)?.bottom ?: 0f, system.getTop(density).toFloat()),
            right = window.right - system.getRight(density, LayoutDirection.Ltr),
            bottom = minOf(place(NAV_BAR_TAG)?.top ?: bottom, bottom),
        )
    }

    private fun ComposeUiTest.window(): Rect = onRoot().fetchSemanticsNode().boundsInRoot

    /** Changes the chrome to [to], and gives what [look] sees in each frame until all is at rest. */
    private fun <T> ComposeUiTest.framesOf(to: ShellChrome, look: () -> T): List<T> {
        waitForIdle()
        mainClock.autoAdvance = false
        chrome = to
        val frames = List(FRAMES) {
            mainClock.advanceTimeByFrame()
            look()
        }
        mainClock.autoAdvance = true
        waitForIdle()
        return frames
    }

    private fun assertMovesSmoothly(edges: List<Float>, from: Float, to: Float, what: String) {
        val distance = abs(to - from)
        assertTrue(distance > 1f, "$what does not move at all")
        assertEquals(from, edges.first(), distance / 4, "$what jumped off: $edges")
        assertEquals(to, edges.last(), 0.5f, "$what did not arrive: $edges")
        edges.zipWithNext().forEach { (a, b) ->
            val step = (b - a) * if (to > from) 1 else -1
            assertTrue(step in -0.5f..distance / 4, "$what jumped from $a to $b: $edges")
        }
    }

    @Test
    fun `a rail slides out and back, and the screen beside it follows`() = runComposeUiTest {
        setContent { Shell(WidthClass.MEDIUM) }
        waitForIdle()
        val rail = checkNotNull(place(NAV_RAIL_TAG)).width

        val out = framesOf(ShellChrome(showNavBar = false)) {
            place(SCREEN)!!.left to (place(NAV_RAIL_TAG)?.right ?: 0f)
        }
        assertMovesSmoothly(out.map { it.first }, rail, 0f, "the screen's edge")
        out.forEach { (screen, railEdge) -> assertEquals(railEdge, screen, 1f, "a gap beside the rail") }

        val back = framesOf(ShellChrome.Default) { place(SCREEN)!!.left }
        assertMovesSmoothly(back, 0f, rail, "the screen's edge")
    }

    @Test
    fun `a bottom bar slides out and back, and the screen above it follows`() = runComposeUiTest {
        setContent { Shell(WidthClass.COMPACT) }
        waitForIdle()
        val bottom = window().bottom
        val bar = checkNotNull(place(NAV_BAR_TAG)).height

        val out = framesOf(ShellChrome(showNavBar = false)) {
            place(SCREEN)!!.bottom to (place(NAV_BAR_TAG)?.top ?: bottom)
        }
        assertMovesSmoothly(out.map { it.first }, bottom - bar, bottom, "the screen's edge")
        out.forEach { (screen, barEdge) -> assertEquals(barEdge, screen, 1f, "a gap above the bar") }

        val back = framesOf(ShellChrome.Default) { place(SCREEN)!!.bottom }
        assertMovesSmoothly(back, bottom, bottom - bar, "the screen's edge")
    }

    @Test
    fun `a page is what the sliding bars leave free in every frame`() = WidthClass.entries.forEach { widthClass ->
        chrome = ShellChrome.Default
        runComposeUiTest {
            setContent { Shell(widthClass) }
            waitForIdle()
            val navTag = if (widthClass == WidthClass.COMPACT) NAV_BAR_TAG else NAV_RAIL_TAG
            listOf(HIDDEN, ShellChrome.Default).forEach { next ->
                val frames = framesOf(next) { Triple(besideBars() to place(PAGE)!!, shownOf(TOP_BAR), shownOf(navTag)) }
                frames.forEach { (page, top, nav) ->
                    val (free, place) = page
                    listOf(
                        free.left to place.left,
                        free.top to place.top,
                        free.right to place.right,
                        free.bottom to place.bottom,
                    ).forEach { (bar, edge) -> assertEquals(bar, edge, 1f, "$widthClass: $place is not $free") }
                    assertEquals(top, nav, 0.03f, "$widthClass: the bars don't move as one")
                }
                assertEquals(if (next == HIDDEN) 0f else 1f, frames.last().second, 0.01f)
            }
        }
    }

    /** How much of the bar [tag] is in the window, from 0 to 1. */
    private fun ComposeUiTest.shownOf(tag: String): Float {
        val bar = place(tag) ?: return 0f
        val inWindow = bar.intersect(window())
        return when (tag) {
            NAV_RAIL_TAG -> inWindow.width / bar.width
            else -> inWindow.height / bar.height
        }.coerceAtLeast(0f)
    }

    @Test
    fun `with animations off the bars take one step`() = runComposeUiTest {
        setContent { Shell(WidthClass.MEDIUM, scale = 0f) }
        listOf(HIDDEN, ShellChrome.Default).forEach { next ->
            val edges = framesOf(next) { place(SCREEN)!!.run { left to top } }
            assertTrue(edges.distinct().size <= 2, "the bars took several steps: ${edges.distinct()}")
        }
    }

    @Test
    fun `bars at rest wait for no frame`() = runComposeUiTest {
        mainClock.autoAdvance = false
        setContent { Shell(WidthClass.COMPACT) }
        // Two frames for what runs once. The bars would take far longer.
        repeat(2) { mainClock.advanceTimeByFrame() }
        assertTrue(Recomposer.runningRecomposers.value.none { it.hasPendingWork }, "something still animates")

        chrome = HIDDEN
        repeat(2) { mainClock.advanceTimeByFrame() }
        assertTrue(Recomposer.runningRecomposers.value.any { it.hasPendingWork }, "the bars don't animate")
    }

    @Test
    fun `bars turned back on their way end where they were last sent`() = runComposeUiTest {
        setContent { Shell(WidthClass.COMPACT) }
        listOf(1, 2, 8).forEach { frames ->
            listOf(HIDDEN to ShellChrome.Default, ShellChrome.Default to HIDDEN).forEach { (away, last) ->
                chrome = last
                waitForIdle()
                mainClock.autoAdvance = false
                chrome = away
                repeat(frames) { mainClock.advanceTimeByFrame() }
                chrome = last
                mainClock.autoAdvance = true
                waitForIdle()
                val shown = if (last == HIDDEN) 0f else 1f
                assertEquals(shown to shown, shownOf(TOP_BAR) to shownOf(NAV_BAR_TAG), "$last after $frames frames")
            }
        }
    }

    @Test
    fun `in a right-to-left window the rail slides out on the right`() = runComposeUiTest {
        setContent {
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) { Shell(WidthClass.MEDIUM) }
        }
        waitForIdle()
        val window = window()
        val rail = checkNotNull(place(NAV_RAIL_TAG))
        assertEquals(window.right, rail.right, 0.5f)

        val out = framesOf(HIDDEN) { place(SCREEN)!!.right to (place(NAV_RAIL_TAG)?.left ?: window.right) }
        assertMovesSmoothly(out.map { it.first }, window.right - rail.width, window.right, "the screen's edge")
        out.forEach { (screen, railEdge) -> assertEquals(railEdge, screen, 1f, "a gap beside the rail") }
    }

    @Test
    fun `a tap on a bar does not reach the page`() = WidthClass.entries.forEach { widthClass ->
        runComposeUiTest {
            setContent { Shell(widthClass) }
            listOf(TOP_BAR, if (widthClass == WidthClass.COMPACT) NAV_BAR_TAG else NAV_RAIL_TAG).forEach { bar ->
                onNodeWithTag(bar).performTouchInput { click(bottomRight - Offset(4f, 4f)) }
            }
            waitForIdle()
            assertEquals(0, pageTaps, "$widthClass: a tap on a bar reached the page")
        }
    }

    private companion object {
        val HIDDEN = ShellChrome(showTopBar = false, showNavBar = false)

        /** Longer than the bars take. */
        const val FRAMES = 30
    }
}
