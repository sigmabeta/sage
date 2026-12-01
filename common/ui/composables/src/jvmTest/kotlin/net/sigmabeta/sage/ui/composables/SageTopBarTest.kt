package net.sigmabeta.sage.ui.composables

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.dp
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@OptIn(ExperimentalTestApi::class)
class SageTopBarTest {
    private class Host {
        var route by mutableStateOf("home")
        var title by mutableStateOf("Home")
        var scale by mutableStateOf(1f)
        var leading by mutableStateOf<TopBarLeading>(TopBarLeading.None)
        var expanderPresent by mutableStateOf(true)
        var unrelated by mutableStateOf(0)
        var visible by mutableStateOf(true)
        var centered by mutableStateOf(false)
        var scroll: TopBarScroll? = null
    }

    private fun ComposeUiTest.setUp(host: Host = Host()): Host {
        setContent {
            CompositionLocalProvider(LocalAnimationScale provides host.scale) {
                val scroll = rememberTopBarScroll()
                host.scroll = scroll
                // Reads the counter so a recomposition happens without the route changing.
                Text("recomposed ${host.unrelated}", Modifier.testTag("counter"))
                if (host.expanderPresent) ReExpandTopBarOnRouteChange(scroll, host.route)
                Column(Modifier.fillMaxSize().topBarNestedScroll(scroll)) {
                    SageTopBar(
                        title = host.title,
                        scroll = scroll,
                        leading = host.leading,
                        visible = host.visible,
                        centered = host.centered,
                        actions = { Text("act", Modifier.testTag("action")) },
                    )
                    LazyColumn(Modifier.testTag("list").fillMaxSize()) {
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
    fun `the first composition does not expand a bar that was already collapsed`() = runComposeUiTest {
        val host = Host().apply { expanderPresent = false }
        setUp(host)
        collapseBar(host)
        mainClock.autoAdvance = false

        host.expanderPresent = true
        mainClock.advanceTimeBy(1_000)

        assertEquals(1f, host.scroll!!.collapsedFraction, 0.01f)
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
        assertEquals(outgoing.center.x, incoming.center.x, 1f, "both titles share a centre line")
    }
}
