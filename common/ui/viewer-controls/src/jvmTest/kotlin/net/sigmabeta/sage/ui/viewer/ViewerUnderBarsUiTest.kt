@file:OptIn(ExperimentalTestApi::class)

package net.sigmabeta.sage.ui.viewer

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.click
import androidx.compose.ui.test.doubleClick
import androidx.compose.ui.test.hasContentDescriptionExactly
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.toSize
import cafe.adriel.voyager.core.screen.Screen
import net.sigmabeta.sage.list.WidthClass
import net.sigmabeta.sage.pdf.DocumentRegionDecoder
import net.sigmabeta.sage.pdf.DocumentRegionDecoderSource
import net.sigmabeta.sage.ui.navscaffold.NAV_BAR_TAG
import net.sigmabeta.sage.ui.navscaffold.NAV_RAIL_TAG
import net.sigmabeta.sage.ui.navscaffold.ShellNavItem
import net.sigmabeta.sage.ui.navscaffold.underShellBars
import net.sigmabeta.sage.ui.pagestrip.DecoderState
import net.sigmabeta.sage.ui.pagestrip.StripDocument
import net.sigmabeta.sage.ui.pagestrip.rememberDocumentStripState
import net.sigmabeta.sage.ui.pagestrip.rememberPageStripState
import net.sigmabeta.sage.ui.tabshell.LocalShellNavigator
import net.sigmabeta.sage.ui.tabshell.SageTabShell
import net.sigmabeta.sage.ui.tabshell.ShellNavigator
import net.sigmabeta.sage.ui.tabshell.ShellTab
import net.sigmabeta.sage.ui.tabshell.ShellTopBarOptions
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

private const val CANT_OPEN = "This document could not be opened at all"
private const val TRY_AGAIN = "Try again"

/** A viewer in the real tab shell, whose bars come and go over a Page that stays as it is. */
class ViewerUnderBarsUiTest {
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

    private fun ComposeUiTest.openViewer(widthClass: WidthClass, content: @Composable BoxScope.() -> Unit) {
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
        setContent {
            EdgeToEdgeWindow()
            MaterialTheme {
                Box(Modifier.testTag(VIEWPORT)) { SageTabShell(tabs, widthClass, topBar) }
            }
        }
        waitForIdle()
        runOnIdle { navigator.push(ViewerScreen(content)) }
        settle()
    }

    @Composable
    private fun BoxScope.Strip() {
        val controls by viewer.controls.state.collectAsState()
        ViewerPageStrip(
            state = rememberPageStripState(0, onFocusedPageChange = { viewer.focusedPage = it }),
            decoder = pages,
            controls = controls,
            actionSink = viewer,
        )
    }

    private fun SemanticsNode.place() = Rect(positionInRoot, size.toSize())

    /** Where a Page is, at the size it has before any zoom. */
    private fun ComposeUiTest.page(number: Int = 1): Rect =
        onNode(hasContentDescriptionExactly("page $number")).fetchSemanticsNode().place()

    /** How wide a Page is drawn, zoom and all. */
    private fun ComposeUiTest.pageWidth(): Float = page(2).left - page(1).left

    private fun ComposeUiTest.assertPageStaysAsTheBarsHideAndShow(what: String) {
        val before = page()
        val width = pageWidth()
        pages.decoded.clear()
        mainClock.autoAdvance = false
        listOf(false, true).forEach { visible ->
            barsVisible = visible
            repeat(FRAMES) {
                mainClock.advanceTimeByFrame()
                assertEquals(before, page(), "$what: the Page moved, bars visible: $visible")
                assertEquals(width, pageWidth(), "$what: the Page was scaled, bars visible: $visible")
            }
        }
        mainClock.autoAdvance = true
        settle()
        assertEquals(before, page(), what)
        assertEquals(emptyList(), pages.decoded.toList(), "$what: the Page was decoded again")
    }

    private fun overWidths(block: ComposeUiTest.(WidthClass) -> Unit) =
        listOf(WidthClass.COMPACT, WidthClass.EXPANDED).forEach { runComposeUiTest { block(it) } }

    @Test
    fun `the Page keeps its place, scale and pixels as the bars hide and show`() = overWidths {
        openViewer(it) { Strip() }
        assertTrue(pages.decoded.isNotEmpty(), "nothing was decoded")
        assertPageStaysAsTheBarsHideAndShow("$it")
    }

    @Test
    fun `a zoomed Page keeps its place, scale and pixels too`() = overWidths {
        openViewer(it) { Strip() }
        val whole = pageWidth()
        onNodeWithTag(VIEWPORT).performTouchInput { doubleClick() }
        settle()
        assertTrue(viewer.controls.state.value.isZoomed, "$it: not zoomed")
        assertTrue(pageWidth() > whole * 1.2f, "$it: the Page did not zoom")
        assertPageStaysAsTheBarsHideAndShow("$it, zoomed")
    }

    @Test
    fun `a swipe goes on as the bars hide and show`() = listOf(true, false).forEach { visibleBefore ->
        runComposeUiTest {
            viewer.focusedPage = 0
            openViewer(WidthClass.COMPACT) { Box(Modifier.underShellBars().size(PORTRAIT)) { Strip() } }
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
            mainClock.autoAdvance = true
            settle()
            assertEquals(1, viewer.focusedPage, "the swipe was lost, bars visible before: $visibleBefore")
        }
    }

    @Test
    fun `the strip has the whole window from the start`() = overWidths {
        openViewer(it) { Strip() }
        val window = onRoot().fetchSemanticsNode().boundsInRoot
        val page = page()
        assertEquals(window.center.y, page.center.y, 1f, "$it: the Page is not in the window's middle")
        // As high as the window, unless that makes it wider than the window.
        val height = minOf(window.height, window.width / GreyPages.ASPECT)
        assertEquals(height, page.height, 1f, "$it: the Page does not fit the window")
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
        val topBar = onNodeWithTag("sage-tab-shell-top-bar").fetchSemanticsNode().place()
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
        listOf("sage-tab-shell-top-bar", if (widthClass == WidthClass.COMPACT) NAV_BAR_TAG else NAV_RAIL_TAG)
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
        const val SWIPE_STEPS = 12
    }
}
