package net.sigmabeta.sage.ui.composables

import androidx.compose.animation.core.animate
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.saveable.LocalSaveableStateRegistry
import androidx.compose.runtime.saveable.SaveableStateRegistry
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@OptIn(ExperimentalTestApi::class, ExperimentalMaterial3Api::class)
class SageTopBarTest {
    private class Host {
        var route by mutableStateOf("home")
        var reExpand by mutableStateOf(true)
        var title by mutableStateOf("Home")
        var scale by mutableStateOf(1f)
        var leading by mutableStateOf<TopBarLeading>(TopBarLeading.None)
        var expanderPresent by mutableStateOf(true)
        var unrelated by mutableStateOf(0)
        var visible by mutableStateOf(true)
        var centered by mutableStateOf(false)
        var scroll: TopBarScroll? = null
        var reference by mutableStateOf(0f)
        var isHeld by mutableStateOf(false)
    }

    private fun ComposeUiTest.setUp(host: Host = Host()): Host {
        setContent {
            CompositionLocalProvider(LocalAnimationScale provides host.scale) {
                val scroll = rememberTopBarScroll()
                host.scroll = scroll
                // Reads the counter so a recomposition happens without the route changing.
                Text("recomposed ${host.unrelated}", Modifier.testTag("counter"))
                if (host.expanderPresent) ReExpandTopBarOnRouteChange(scroll, host.route, host.reExpand)
                // The same animation, driven directly with the behaviour's own spec; started in the
                // same frame as the expander, so the two can be compared frame by frame.
                val spec = scroll.behavior.snapAnimationSpec!!
                LaunchedEffect(host.route) {
                    animate(scroll.state.heightOffset, 0f, animationSpec = spec) { value, _ -> host.reference = value }
                }
                Column(Modifier.fillMaxSize().topBarNestedScroll(scroll)) {
                    SageTopBar(
                        title = host.title,
                        scroll = scroll,
                        leading = host.leading,
                        visible = host.visible,
                        centered = host.centered,
                        actions = { Text("act", Modifier.testTag("action")) },
                    )
                    val hold = if (host.isHeld) Modifier.holdTopBar(scroll) else Modifier
                    LazyColumn(hold.testTag("list").fillMaxSize()) {
                        items((0 until 60).toList()) { Text("row $it", Modifier.height(48.dp)) }
                    }
                }
            }
        }
        return host
    }

    private fun ComposeUiTest.collapseBar(host: Host) {
        onNodeWithTag("list").performTouchInput { swipeUp() }
        waitForIdle()
        assertEquals(1f, host.scroll!!.collapsedFraction, 0.01f, "the swipe should collapse the bar")
    }

    @Test
    fun `a held bar stays while the list scrolls, and collapses again once let go`() = runComposeUiTest {
        val host = setUp()
        host.isHeld = true
        waitForIdle()
        onNodeWithTag("list").performTouchInput { swipeUp() }
        waitForIdle()
        assertEquals(0f, host.scroll!!.collapsedFraction, 0.001f)
        onNodeWithText("row 0").assertDoesNotExist()

        host.isHeld = false
        waitForIdle()
        collapseBar(host)
    }

    @Test
    fun `a route change expands a collapsed bar over time`() = runComposeUiTest {
        val host = setUp()
        collapseBar(host)
        mainClock.autoAdvance = false

        host.route = "settings"
        mainClock.advanceTimeByFrame()
        mainClock.advanceTimeBy(100)
        val partway = host.scroll!!.collapsedFraction
        assertTrue(partway > 0f && partway < 1f, "mid-animation, was $partway")

        mainClock.advanceTimeBy(1_000)
        assertEquals(0f, host.scroll!!.collapsedFraction, 0.001f)
    }

    @Test
    fun `recomposing with the same route leaves the bar collapsed`() = runComposeUiTest {
        val host = setUp()
        collapseBar(host)
        mainClock.autoAdvance = false

        host.unrelated++
        host.route = "home"
        mainClock.advanceTimeBy(1_000)

        assertEquals(1f, host.scroll!!.collapsedFraction, 0.01f)
    }

    @Test
    fun `a bar restored collapsed expands on the first composition`() = runComposeUiTest {
        // StateRestorationTester is not implemented on the JVM, so save and restore by hand: the
        // second composition gets a registry holding what the first one saved.
        val first = SaveableStateRegistry(null) { true }
        var registry by mutableStateOf(first)
        var shown by mutableStateOf(true)
        var scroll: TopBarScroll? = null
        setContent {
            CompositionLocalProvider(LocalSaveableStateRegistry provides registry) {
                if (shown) {
                    val bar = rememberTopBarScroll()
                    scroll = bar
                    ReExpandTopBarOnRouteChange(bar, "home")
                    Column(Modifier.fillMaxSize().topBarNestedScroll(bar)) {
                        SageTopBar(title = "Home", scroll = bar, leading = TopBarLeading.None)
                        LazyColumn(Modifier.testTag("list").fillMaxSize()) {
                            items((0 until 60).toList()) { Text("row $it", Modifier.height(48.dp)) }
                        }
                    }
                }
            }
        }
        onNodeWithTag("list").performTouchInput { swipeUp() }
        waitForIdle()
        assertEquals(1f, scroll!!.collapsedFraction, 0.01f, "the swipe should collapse the bar")

        // Emulating a configuration change: the saved bar state comes back collapsed, and the
        // effect, running again on the first composition, expands it.
        val saved = first.performSave()
        shown = false
        waitForIdle()
        registry = SaveableStateRegistry(saved) { true }
        mainClock.autoAdvance = false
        shown = true
        mainClock.advanceTimeByFrame()
        assertTrue(scroll.collapsedFraction > 0.5f, "restored collapsed: ${scroll.collapsedFraction}")

        mainClock.advanceTimeBy(2_000)
        assertEquals(0f, scroll.collapsedFraction, 0.001f)
    }

    @Test
    fun `at scale one the bar follows the behaviours own animation frame by frame`() = runComposeUiTest {
        val host = setUp()
        collapseBar(host)
        mainClock.autoAdvance = false

        host.route = "settings"
        mainClock.advanceTimeByFrame()
        repeat(40) { frame ->
            mainClock.advanceTimeByFrame()
            assertEquals(host.reference, host.scroll!!.state.heightOffset, 0.001f, "frame $frame")
        }
    }

    private fun millisToExpand(scale: Float): Long {
        var millis = 0L
        runComposeUiTest {
            val host = Host().apply { this.scale = scale }
            setUp(host)
            collapseBar(host)
            mainClock.autoAdvance = false
            host.route = "settings"
            mainClock.advanceTimeByFrame()
            val start = mainClock.currentTime
            while (host.scroll!!.collapsedFraction > 0.01f && mainClock.currentTime - start < 20_000) {
                mainClock.advanceTimeBy(8)
            }
            millis = mainClock.currentTime - start
        }
        return millis
    }

    @Test
    fun `scale two takes about twice as long to expand`() {
        val one = millisToExpand(1f)
        val two = millisToExpand(2f)
        assertTrue(one > 0, "scale one animates: $one")
        assertEquals(2.0, two.toDouble() / one, 0.2, "scale one $one ms, scale two $two ms")
    }

    @Test
    fun `a second route change mid-animation continues from where the bar is`() = runComposeUiTest {
        val host = setUp()
        collapseBar(host)
        mainClock.autoAdvance = false

        host.route = "a"
        mainClock.advanceTimeByFrame()
        mainClock.advanceTimeBy(100)
        val before = host.scroll!!.collapsedFraction

        host.route = "b"
        mainClock.advanceTimeByFrame()
        val after = host.scroll!!.collapsedFraction
        assertTrue(after <= before + 0.05f, "no jump back to collapsed: $before -> $after")
        assertTrue(after > 0f, "not snapped open either: $after")

        mainClock.advanceTimeBy(1_000)
        assertEquals(0f, host.scroll!!.collapsedFraction, 0.001f)
    }

    @Test
    fun `a running expansion completes across a route change that does not re-expand`() = runComposeUiTest {
        val host = setUp()
        collapseBar(host)
        mainClock.autoAdvance = false

        host.route = "a"
        mainClock.advanceTimeByFrame()
        mainClock.advanceTimeBy(100)
        val before = host.scroll!!.collapsedFraction
        assertTrue(before > 0f && before < 1f, "mid-animation, was $before")

        host.route = "b"
        host.reExpand = false
        mainClock.advanceTimeByFrame()
        assertTrue(host.scroll!!.collapsedFraction <= before, "no jump back towards collapsed")
        mainClock.advanceTimeBy(1_000)
        assertEquals(0f, host.scroll!!.collapsedFraction, 0.001f)
    }

    @Test
    fun `a route change that does not re-expand leaves a resting bar, and the next one expands it`() =
        runComposeUiTest {
            val host = setUp()
            collapseBar(host)
            val resting = host.scroll!!.collapsedFraction

            host.route = "a"
            host.reExpand = false
            waitForIdle()
            assertEquals(resting, host.scroll!!.collapsedFraction)

            host.reExpand = true
            waitForIdle()
            assertEquals(resting, host.scroll!!.collapsedFraction, "the route did not change")

            host.route = "home"
            waitForIdle()
            assertEquals(0f, host.scroll!!.collapsedFraction, 0.001f)
        }

    @Test
    fun `a bar scrolled away during an expansion stays away when a route change does not re-expand`() =
        runComposeUiTest {
            val host = setUp()
            collapseBar(host)
            mainClock.autoAdvance = false
            host.route = "a"
            mainClock.advanceTimeByFrame()
            mainClock.advanceTimeBy(50)
            assertTrue(host.scroll!!.collapsedFraction > 0f, "the bar is still expanding")

            onNodeWithTag("list").performTouchInput { swipeUp(durationMillis = 1_000) }
            mainClock.autoAdvance = true
            waitForIdle()
            val scrolled = host.scroll!!.collapsedFraction
            assertEquals(1f, scrolled, 0.01f, "the swipe should collapse the bar")

            host.route = "b"
            host.reExpand = false
            waitForIdle()
            assertEquals(scrolled, host.scroll!!.collapsedFraction)
        }

    @Test
    fun `scale zero snaps the bar open`() = runComposeUiTest {
        val host = Host().apply { scale = 0f }
        setUp(host)
        collapseBar(host)
        mainClock.autoAdvance = false

        host.route = "settings"
        mainClock.advanceTimeByFrame()
        mainClock.advanceTimeByFrame()

        assertEquals(0f, host.scroll!!.collapsedFraction, 0.001f)
    }

    @Test
    fun `a larger scale expands more slowly`() {
        fun fractionAfter(scale: Float): Float {
            var result = 0f
            runComposeUiTest {
                val host = Host().apply { this.scale = scale }
                setUp(host)
                collapseBar(host)
                mainClock.autoAdvance = false
                host.route = "settings"
                mainClock.advanceTimeByFrame()
                mainClock.advanceTimeBy(150)
                result = host.scroll!!.collapsedFraction
            }
            return result
        }

        assertTrue(fractionAfter(3f) > fractionAfter(1f))
    }

    @Test
    fun `the leading buttons are described and clickable`() = runComposeUiTest {
        var menu = 0
        var back = 0
        val host = setUp()
        host.leading = TopBarLeading.Menu("Open the menu", { menu++ })
        onNodeWithContentDescription("Open the menu").assertIsDisplayed().performClick()
        assertEquals(1, menu)

        host.leading = TopBarLeading.Back("Go back", { back++ })
        onNodeWithContentDescription("Go back").assertIsDisplayed().performClick()
        assertEquals(1, back)
        onNodeWithContentDescription("Open the menu").assertDoesNotExist()
    }

    @Test
    fun `no leading affordance when none is given`() = runComposeUiTest {
        setUp()
        onNodeWithContentDescription("Go back").assertDoesNotExist()
    }

    @Test
    fun `the actions slot is shown`() = runComposeUiTest {
        setUp()
        onNodeWithTag("action").assertIsDisplayed()
    }

    @Test
    fun `a hidden bar is not composed`() = runComposeUiTest {
        val host = setUp()
        host.visible = false
        waitForIdle()
        onNodeWithText("Home").assertDoesNotExist()
    }

    @Test
    fun `a centred title stays centred while it crossfades`() = runComposeUiTest {
        val host = Host().apply {
            centered = true
            title = "Short"
        }
        setUp(host)
        mainClock.autoAdvance = false

        host.title = "A considerably longer title"
        mainClock.advanceTimeByFrame()
        mainClock.advanceTimeBy(60)

        val outgoing = onNodeWithText("Short").fetchSemanticsNode().boundsInRoot
        val incoming = onNodeWithText("A considerably longer title").fetchSemanticsNode().boundsInRoot
        val tolerance = with(density) { 1.dp.toPx() }
        assertEquals(outgoing.center.x, incoming.center.x, tolerance, "both titles share a centre line")
    }

    /**
     * The title's ink: every pixel in the bar, short of the actions, that differs from the bar's
     * background. Read from pixels rather than semantics bounds, which can keep a title's old offset
     * after the box around it shrinks.
     */
    private fun ComposeUiTest.titleInk(): Set<IntOffset> {
        val scale = density.density
        fun px(dp: Float): Int = (dp * scale).roundToInt()
        val action = onNodeWithTag("action").fetchSemanticsNode().boundsInRoot
        val actionsStart = action.left.toInt()
        // The action text is centred in the 64 dp bar; measuring from it ignores the window's status bar.
        val barTop = action.center.y - px(32f)
        val pixels = onRoot().captureToImage().toPixelMap()
        val background = pixels[actionsStart - px(8f), (barTop + px(2f)).toInt()]
        val ink = HashSet<IntOffset>()
        val top = (barTop + px(8f)).toInt()
        for (y in top until (barTop + px(56f)).toInt()) {
            for (x in 0 until actionsStart - px(4f)) {
                if (pixels[x, y] != background) ink += IntOffset(x, y)
            }
        }
        return ink
    }

    private fun Set<IntOffset>.columns(): IntRange = minOf { it.x }..maxOf { it.x }

    /**
     * Changes the title from [from] to [to] and checks, through the middle of the crossfade, that the
     * ink is the two settled titles laid over each other: neither title slides off where it settles,
     * and neither is cut off by a resizing box. The settled titles share the edge the bar holds
     * still: the start edge, or the centre line when [centered].
     */
    private fun assertTitleHoldsStillThroughCrossfade(centered: Boolean, from: String, to: String) =
        runComposeUiTest {
            val host = Host().apply {
                this.centered = centered
                title = from
            }
            setUp(host)
            waitForIdle()
            val settledFrom = titleInk()
            mainClock.autoAdvance = false

            host.title = to
            mainClock.advanceTimeByFrame()
            // From the fourth frame both titles are opaque enough for their faintest pixels to show.
            val midway = (1..10).map {
                mainClock.advanceTimeBy(16)
                titleInk()
            }.drop(3)
            mainClock.autoAdvance = true
            waitForIdle()
            val settledTo = titleInk()

            val from = settledFrom.columns()
            val to = settledTo.columns()
            val oneDp = with(density) { 1.dp.toPx() }
            if (centered) {
                val centre: (IntRange) -> Float = { (it.first + it.last) / 2f }
                assertEquals(centre(from), centre(to), oneDp, "settled titles share a centre")
            } else {
                assertEquals(from.first.toFloat(), to.first.toFloat(), 2 * oneDp, "settled titles share a start edge")
            }
            val both = settledFrom + settledTo
            midway.forEachIndexed { frame, ink ->
                val stray = (ink - both).size
                val missing = (both - ink).size
                // Some slack for the faintest anti-aliased edge pixels, which a partial fade can lose.
                assertTrue(stray <= both.size / 50, "frame ${frame + 3}: $stray pixels inked away from both titles")
                assertTrue(missing <= both.size / 20, "frame ${frame + 3}: $missing of ${both.size} pixels cut off")
            }
        }

    @Test
    fun `a start-aligned title holds its start edge while it crossfades to a longer one`() =
        assertTitleHoldsStillThroughCrossfade(centered = false, from = "Short", to = "A considerably longer title")

    @Test
    fun `a start-aligned title holds its start edge while it crossfades to a shorter one`() =
        assertTitleHoldsStillThroughCrossfade(centered = false, from = "A considerably longer title", to = "Short")

    @Test
    fun `a centred title holds its centre while it crossfades to a longer one`() =
        assertTitleHoldsStillThroughCrossfade(centered = true, from = "Short", to = "A considerably longer title")

    @Test
    fun `a centred title holds its centre while it crossfades to a shorter one`() =
        assertTitleHoldsStillThroughCrossfade(centered = true, from = "A considerably longer title", to = "Short")
}
