@file:OptIn(ExperimentalTestApi::class)

package net.sigmabeta.sage.ui.viewer

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.click
import androidx.compose.ui.test.doubleClick
import androidx.compose.ui.test.hasContentDescriptionExactly
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.toSize
import cafe.adriel.voyager.core.screen.Screen
import net.sigmabeta.sage.list.WidthClass
import net.sigmabeta.sage.pdf.DocumentRegionDecoder
import net.sigmabeta.sage.pdf.DocumentRegionDecoderSource
import net.sigmabeta.sage.ui.composables.LocalAnimationScale
import net.sigmabeta.sage.ui.navscaffold.NAV_BAR_TAG
import net.sigmabeta.sage.ui.navscaffold.NAV_RAIL_TAG
import net.sigmabeta.sage.ui.navscaffold.ShellNavItem
import net.sigmabeta.sage.ui.pagestrip.DecoderState
import net.sigmabeta.sage.ui.pagestrip.StripDocument
import net.sigmabeta.sage.ui.pagestrip.rememberDocumentStripState
import net.sigmabeta.sage.ui.pagestrip.rememberPageStripState
import net.sigmabeta.sage.ui.tabshell.LocalShellNavigator
import net.sigmabeta.sage.ui.tabshell.SageTabShell
import net.sigmabeta.sage.ui.tabshell.ShellNavigator
import net.sigmabeta.sage.ui.tabshell.ShellTab
import net.sigmabeta.sage.ui.tabshell.ShellTopBarOptions
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

private const val CANT_OPEN = "This document could not be opened at all"
private const val TRY_AGAIN = "Try again"

private const val TOP_BAR = "sage-tab-shell-top-bar"

/**
 * A viewer in the real tab shell: its Page's area follows the bars as they come and go. On a device the system's
 * own bars stay hidden, as they slide in real time and not by the test's clock: `PageBesideBarsDeviceTest` has those.
 */
class ViewerBesideBarsUiTest {
    private val viewer = TestViewer()
    private val pages = CountingPages()
    private var barsVisible by mutableStateOf(true)
    private lateinit var navigator: ShellNavigator

    /** What is decoded, so that a change of scale or of size shows. */
    private class CountingPages(private val pages: GreyPages = GreyPages(PAGES)) : DocumentRegionDecoder by pages {
        val decoded = mutableListOf<Pair<IntRect, Int>>()

        override suspend fun decodeRegion(region: IntRect, sampleSize: Int): ImageBitmap {
            decoded += region to sampleSize
            return pages.decodeRegion(region, sampleSize)
        }
    }

    private object Root : Screen {
        override val key = "root"

        @Composable
        override fun Content() = Text("Root")
    }

    private inner class ViewerScreen(private val content: @Composable BoxScope.() -> Unit) : Screen {
        override val key = "viewer"

        @Composable
        override fun Content() {
            ViewerChrome(visible = barsVisible)
            ViewerSurface(viewer, content = content)
        }
    }

    private fun ComposeUiTest.openViewer(
        widthClass: WidthClass,
        animationScale: Float = 1f,
        content: @Composable BoxScope.() -> Unit,
    ) {
        barsVisible = true
        val item = ShellNavItem(key = "home", label = "Home", icon = { Box(Modifier.size(24.dp)) })
        val tabs = listOf(object : ShellTab(navItem = item, root = Root) {})
        val topBar = ShellTopBarOptions(
            menuDescription = "Menu",
            backDescription = "Back",
            onMenu = null,
            actions = {
                val current = LocalShellNavigator.current
                SideEffect { navigator = current }
            },
        )
        lateinit var system: WindowInsets
        setContent {
            EdgeToEdgeWindow()
            HideSystemBars()
            val insets = WindowInsets.systemBars
            SideEffect { system = insets }
            CompositionLocalProvider(LocalAnimationScale provides animationScale) {
                MaterialTheme {
                    Box(Modifier.testTag(VIEWPORT)) { SageTabShell(tabs, widthClass, topBar) }
                }
            }
        }
        waitForIdle()
        waitUntil(timeoutMillis = 5_000) { system.getTop(density) == 0 && system.getBottom(density) == 0 }
        runOnIdle { navigator.push(ViewerScreen(content)) }
        settle()
    }

    @Composable
    private fun BoxScope.Strip(initialPage: Int = 0, scrollFreely: Boolean = false) {
        val controls by viewer.controls.state.collectAsState()
        ViewerPageStrip(
            state = rememberPageStripState(initialPage, onFocusedPageChange = { viewer.focusedPage = it }),
            decoder = pages,
            controls = controls,
            actionSink = viewer,
            scrollFreelyInPortrait = scrollFreely,
        )
    }

    private fun SemanticsNode.place() = Rect(positionInRoot, size.toSize())

    private fun ComposeUiTest.placeOf(tag: String): Rect? =
        onAllNodesWithTag(tag).fetchSemanticsNodes().singleOrNull()?.place()

    /** Where the Pages may be: the strip's own bounds. */
    private fun ComposeUiTest.area(): Rect {
        val isStrip = SemanticsMatcher.keyIsDefined(SemanticsProperties.HorizontalScrollAxisRange)
        return onNode(isStrip).fetchSemanticsNode().place()
    }

    /** What the bars leave free of the window now. */
    private fun ComposeUiTest.besideBars(): Rect {
        val window = onRoot().fetchSemanticsNode().boundsInRoot
        return Rect(
            left = placeOf(NAV_RAIL_TAG)?.right ?: 0f,
            top = placeOf(TOP_BAR)?.bottom ?: 0f,
            right = window.right,
            bottom = placeOf(NAV_BAR_TAG)?.top ?: window.bottom,
        )
    }

    /** Where a Page is, at the size it has before any zoom. */
    private fun ComposeUiTest.page(number: Int = 1): Rect =
        onNode(hasContentDescriptionExactly("page $number")).fetchSemanticsNode().place()

    /** How wide a Page is drawn, zoom and all. */
    private fun ComposeUiTest.pageWidth(): Float = page(2).left - page(1).left

    /** Shows or hides the bars, and calls [look] in each frame until they are at rest. */
    private fun ComposeUiTest.slideBars(visible: Boolean, frames: Int = FRAMES, look: () -> Unit = {}) {
        mainClock.autoAdvance = false
        barsVisible = visible
        repeat(frames) {
            mainClock.advanceTimeByFrame()
            look()
        }
    }

    private fun ComposeUiTest.rest() {
        mainClock.autoAdvance = true
        settle()
    }

    private fun assertNear(expected: Rect, actual: Rect, message: String, tolerance: Float = 1f) {
        val apart = listOf(
            expected.left - actual.left,
            expected.top - actual.top,
            expected.right - actual.right,
            expected.bottom - actual.bottom,
        )
        assertTrue(apart.all { abs(it) <= tolerance }, "$message: expected $expected, was $actual")
    }

    private fun overWidths(block: ComposeUiTest.(WidthClass) -> Unit) =
        listOf(WidthClass.COMPACT, WidthClass.EXPANDED).forEach { runComposeUiTest { block(it) } }

    @Test
    fun `the Page's area is what the bars leave free in every frame`() = overWidths { widthClass ->
        openViewer(widthClass) { Strip() }
        assertNear(besideBars(), area(), "$widthClass, at rest")
        listOf(false, true).forEach { visible ->
            val heights = mutableListOf<Float>()
            slideBars(visible) {
                assertNear(besideBars(), area(), "$widthClass, bars visible: $visible")
                heights += area().height
            }
            val isMidway = heights.distinct().size > FRAMES / 3
            assertTrue(isMidway, "$widthClass, bars visible: $visible: the area jumped: $heights")
            rest()
            assertNear(besideBars(), area(), "$widthClass, bars visible: $visible, at rest")
        }
        slideBars(visible = false)
        rest()
        assertEquals(onRoot().fetchSemanticsNode().boundsInRoot, area(), "$widthClass: not the whole window")
    }

    @Test
    fun `with animations off the Page's area takes one step`() = overWidths { widthClass ->
        openViewer(widthClass, animationScale = 0f) { Strip(initialPage = 1) }
        val page = page(2)
        listOf(false, true).forEach { visible ->
            val areas = mutableListOf(area())
            slideBars(visible) {
                assertNear(besideBars(), area(), "$widthClass, bars visible: $visible")
                areas += area()
            }
            assertEquals(2, areas.distinct().size, "$widthClass, bars visible: $visible: more than one step: $areas")
            rest()
        }
        assertNear(page, page(2), "$widthClass: the Page after the bars")
    }

    @Test
    fun `a whole Page stays whole and centred as the bars move`() = overWidths { widthClass ->
        openViewer(widthClass) { Box(Modifier.width(NARROW)) { Strip(initialPage = 1) } }
        listOf(false, true).forEach { visible ->
            val widths = mutableListOf<Float>()
            slideBars(visible) {
                val area = area()
                val page = page(2)
                val what = "$widthClass, bars visible: $visible"
                assertEquals(minOf(area.width, area.height * GreyPages.ASPECT), page.width, 1f, "$what: its size")
                assertEquals(area.center.x, page.center.x, 1.5f, "$what: not centred across")
                assertEquals(area.center.y, page.center.y, 1.5f, "$what: not centred up and down")
                widths += page.width
            }
            widths.zipWithNext().forEach { (a, b) ->
                assertTrue(if (visible) b <= a else b >= a, "$widthClass: the Page's size went back: $widths")
            }
            rest()
        }
    }

    /** Opens a strip, [prepare]s it, and has the bars go and come back in each way: it must be as it was. */
    private fun assertSameAfterTheBars(
        what: String,
        width: Dp = Dp.Infinity,
        prepare: ComposeUiTest.() -> Unit,
    ) = overWidths { widthClass ->
        openViewer(widthClass) { Box(Modifier.widthIn(max = width)) { Strip(initialPage = 1) } }
        prepare()
        listOf(FRAMES, 3, FRAMES / 3).forEach { framesAway ->
            val before = page()
            val scale = pageWidth()
            val focused = viewer.focusedPage
            slideBars(visible = false, frames = framesAway)
            if (framesAway == FRAMES) rest()
            slideBars(visible = true)
            rest()
            val case = "$widthClass, $what, turned back after $framesAway frames"
            assertNear(before, page(), case)
            assertEquals(scale, pageWidth(), 0.5f, "$case: the zoom")
            assertEquals(focused, viewer.focusedPage, "$case: the Page")
        }
    }

    @Test
    fun `one Page is as it was after the bars`() = assertSameAfterTheBars("one Page", NARROW) {}

    @Test
    fun `Pages side by side are as they were after the bars`() = assertSameAfterTheBars("side by side") {}

    @Test
    fun `a strip scrolled freely is as it was after the bars`() = assertSameAfterTheBars("scrolled") {
        onNodeWithTag(VIEWPORT).performTouchInput {
            swipeLeft(startX = centerX + 60f, endX = centerX - 60f, durationMillis = 1_000)
        }
        settle()
    }

    @Test
    fun `a zoomed Page is as it was after the bars`() = assertSameAfterTheBars("zoomed") {
        val whole = pageWidth()
        onNodeWithTag(VIEWPORT).performTouchInput { doubleClick(Offset(centerX + 90f, centerY - 130f)) }
        settle()
        assertTrue(viewer.controls.state.value.isZoomed && pageWidth() > whole * 1.2f, "not zoomed")
    }

    /** The point of Page 1 in the middle of the area, as a part of the Page's drawn size. */
    private fun ComposeUiTest.pointRead(): Offset {
        val width = pageWidth()
        val inPage = area().center - page().topLeft
        return Offset(inPage.x / width, inPage.y / (width / GreyPages.ASPECT))
    }

    @Test
    fun `a zoomed Page keeps the spot being read in the middle`() = overWidths { widthClass ->
        openViewer(widthClass) { Strip(initialPage = 1) }
        onNodeWithTag(VIEWPORT).performTouchInput { doubleClick(center) }
        settle()
        val read = pointRead()
        slideBars(visible = false) {
            val apart = pointRead() - read
            assertTrue(apart.getDistance() < 0.01f, "$widthClass: the spot moved by $apart of a Page")
        }
        rest()
        assertTrue((pointRead() - read).getDistance() < 0.01f, "$widthClass: the spot moved at rest")
    }

    @Test
    fun `no Page is decoded as the bars move, and only once when they rest`() = overWidths { widthClass ->
        openViewer(widthClass) { Strip(initialPage = 1) }
        assertTrue(pages.decoded.isNotEmpty(), "nothing was decoded")
        listOf(false, true).forEach { visible ->
            pages.decoded.clear()
            slideBars(visible, frames = SLIDE_FRAMES) {
                assertEquals(emptyList(), pages.decoded.toList(), "$widthClass: decoded, bars visible: $visible")
            }
            rest()
            val decoded = pages.decoded.toList()
            println("Decodes at rest, $widthClass, bars visible: $visible: ${decoded.size}")
            assertEquals(decoded.distinct(), decoded, "$widthClass: decoded more than once")
        }
    }

    @Test
    fun `a Turn goes on as the bars hide and show`() = overWidths { widthClass ->
        openViewer(widthClass) { Box(Modifier.width(NARROW)) { Strip() } }
        listOf(false, true).forEachIndexed { index, visible ->
            mainClock.autoAdvance = false
            onNodeWithTag(TURN_NEXT_TAG).performTouchInput { click() }
            val target = index + 2
            val offCentre = mutableListOf<Float>()
            slideBars(visible) { offCentre += abs(page(target).center.x - area().center.x) }
            rest()
            val case = "$widthClass, bars visible: $visible"
            assertEquals(target - 1, viewer.focusedPage, case)
            assertEquals(area().center.x, page(target).center.x, 1.5f, "$case: not centred")
            val steps = offCentre.zipWithNext { a, b -> a - b }
            val isSteady = steps.all { it > -2f && it < offCentre.first() / 3 }
            assertTrue(isSteady, "$case: the Turn jumped: $offCentre")
        }
    }

    @Test
    fun `a fling goes on as the bars hide and show`() = overWidths { widthClass ->
        openViewer(widthClass) { Strip(scrollFreely = true) }
        listOf(false, true).forEach { visible ->
            mainClock.autoAdvance = false
            onNodeWithTag(VIEWPORT).performTouchInput {
                swipeLeft(startX = centerX, endX = centerX - 80.dp.toPx(), durationMillis = 60)
            }
            repeat(2) { mainClock.advanceTimeByFrame() }
            // In Pages from the strip's start, as their size changes too.
            val released = pointRead().x
            val places = mutableListOf<Float>()
            slideBars(visible) { places += pointRead().x }
            rest()
            places += pointRead().x
            val case = "$widthClass, bars visible: $visible: $places"
            assertTrue(places.last() > released + 0.08f, "the fling stopped at $released, $case")
            places.zipWithNext().forEach { (a, b) -> assertTrue(b - a in -0.01f..0.08f, "the strip jumped, $case") }
        }
    }

    @Test
    fun `a swipe goes on as the bars hide and show`() = listOf(true, false).forEach { visibleBefore ->
        runComposeUiTest {
            viewer.focusedPage = 0
            openViewer(WidthClass.COMPACT) { Box(Modifier.size(PORTRAIT)) { Strip() } }
            barsVisible = visibleBefore
            settle()

            mainClock.autoAdvance = false
            onNodeWithTag(VIEWPORT).performTouchInput { down(Offset(250.dp.toPx(), 300.dp.toPx())) }
            barsVisible = !visibleBefore
            repeat(SWIPE_STEPS) {
                mainClock.advanceTimeByFrame()
                onNodeWithTag(VIEWPORT).performTouchInput { moveBy(Offset(-15.dp.toPx(), 0f)) }
            }
            onNodeWithTag(VIEWPORT).performTouchInput { up() }
            rest()
            assertEquals(1, viewer.focusedPage, "the swipe was lost, bars visible before: $visibleBefore")
        }
    }

    @Test
    fun `the Turn buttons stay clear of the bars`() = overWidths { widthClass ->
        openViewer(widthClass) { Strip() }
        assertClearOfBars(widthClass, tags = listOf(TURN_PREVIOUS_TAG, TURN_NEXT_TAG))
    }

    @Test
    fun `an error on its own stays clear of the bars`() = overWidths { widthClass ->
        openViewer(widthClass) { ViewerError(FAILED, CANT_OPEN, TRY_AGAIN, viewer) }
        assertClearOfBars(widthClass, texts = listOf(CANT_OPEN, TRY_AGAIN))
    }

    @Test
    fun `an error in a strip stays clear of the bars`() = overWidths { widthClass ->
        openViewer(widthClass) { BrokenStrip() }
        assertClearOfBars(widthClass, texts = listOf(CANT_OPEN, TRY_AGAIN))
    }

    @Composable
    private fun BoxScope.BrokenStrip() {
        val strip = rememberDocumentStripState(0, 0, onFocusedChange = { _, _ -> })
        val documents = remember { listOf(StripDocument(0, config(0), 1, GreyPages.ASPECT)) }
        ViewerDocumentStrip(
            state = strip,
            documents = documents,
            source = remember { DocumentRegionDecoderSource { error("broken") } },
            controls = ViewerControlsState(),
            actionSink = viewer,
            placeholder = { key, state ->
                if (state is DecoderState.Failed) {
                    ViewerPlaceholder(key, strip, documents) {
                        ViewerError(state, CANT_OPEN, TRY_AGAIN, viewer, controlsTakeFocus = false)
                    }
                }
            },
        )
    }

    private fun ComposeUiTest.assertClearOfBars(
        widthClass: WidthClass,
        tags: List<String> = emptyList(),
        texts: List<String> = emptyList(),
    ) {
        val isCompact = widthClass == WidthClass.COMPACT
        val nav = onNodeWithTag(if (isCompact) NAV_BAR_TAG else NAV_RAIL_TAG).fetchSemanticsNode().place()
        val topBar = onNodeWithTag(TOP_BAR).fetchSemanticsNode().place()
        val controls = tags.map { it to onNodeWithTag(it).fetchSemanticsNode().place() } +
            texts.map { it to onNodeWithText(it).fetchSemanticsNode().place() }
        controls.forEach { (name, place) ->
            listOf(nav, topBar).forEach { bar ->
                assertFalse(place.overlaps(bar), "$widthClass: $name at $place is under the bar at $bar")
            }
        }
    }

    @Test
    fun `a tap on a bar is no tap on the Page`() = overWidths { widthClass ->
        openViewer(widthClass) { Strip() }
        viewer.actions.clear()
        listOf(TOP_BAR, if (widthClass == WidthClass.COMPACT) NAV_BAR_TAG else NAV_RAIL_TAG)
            .forEach { bar ->
                onNodeWithTag(bar).performTouchInput { click(bottomCenter.copy(y = height - 2f)) }
                settle()
            }
        assertEquals(emptyList(), viewer.sent<ViewerAction>(), "$widthClass")
    }

    private companion object {
        val FAILED = DecoderState.Failed(IllegalStateException("broken"), retry = {})

        /** Longer than the bars take. */
        const val FRAMES = 30

        /** Until the bars have just arrived, either way. */
        const val SLIDE_FRAMES = 22

        /** Room for one Page and parts of its neighbours. */
        val NARROW = 600.dp
        const val SWIPE_STEPS = 12
    }
}
