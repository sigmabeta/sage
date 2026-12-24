package net.sigmabeta.sage.ui.tabshell

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.dp
import cafe.adriel.voyager.core.screen.Screen
import net.sigmabeta.sage.list.WidthClass
import net.sigmabeta.sage.ui.navscaffold.ShellNavItem
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** What an accessibility service sees and does, through the platform's own entry points. UI thread only. */
internal interface AccessibilityClient {
    /** Every text in the tree the service is given. */
    fun texts(): List<String>

    /** The control that shows [text], kept as a service keeps it; null when the tree has none. */
    fun find(text: String): Control?

    fun interface Control {
        /** Asks the platform for a click, and returns whether something took it. */
        fun click(): Boolean
    }
}

/**
 * Clicks of an accessibility service on a screen, or a tab, that is on its way out. A semantics click of the
 * test calls the control's action directly and would not show what a service can still reach.
 */
@OptIn(ExperimentalTestApi::class)
abstract class ServiceClickSpec {
    internal abstract fun ComposeUiTest.accessibilityClient(): AccessibilityClient

    private inner class ControlsScreen(override val key: String) : Screen {
        @Composable
        override fun Content() {
            val navigator = LocalShellNavigator.current
            Column(Modifier.fillMaxSize()) {
                Text("Leave $key", Modifier.fillMaxWidth().height(200.dp).clickable { navigator.back() })
                Text("Count on $key", Modifier.fillMaxWidth().clickable { clicks += key })
            }
        }
    }

    private inner class TestTab(key: String) :
        ShellTab(
            navItem = ShellNavItem(key = key, label = "Tab $key", icon = { Box(Modifier.size(24.dp)) }),
            root = ControlsScreen(key),
        )

    private val clicks = mutableListOf<String>()
    private var outerBacks = 0
    private lateinit var navigator: ShellNavigator

    private fun ComposeUiTest.setupShell() {
        val tabs = listOf(TestTab("home"), TestTab("other"))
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
            MaterialTheme {
                SageTabShell(
                    tabs = tabs,
                    widthClass = WidthClass.COMPACT,
                    topBar = topBar,
                    onOuterBack = { outerBacks++ },
                )
            }
        }
        settle()
    }

    private fun ComposeUiTest.push(key: String) {
        runOnIdle { navigator.push(ControlsScreen(key)) }
        settle()
    }

    /** Screens one and two over the home tab's root, with the clock stopped. */
    internal fun ComposeUiTest.setupStack() {
        setupShell()
        listOf("one", "two").forEach { push(it) }
        mainClock.autoAdvance = false
    }

    /** Runs [change] and stops early in the animation it starts, with [outgoing] still composed. */
    internal fun <T> ComposeUiTest.midAnimation(outgoing: String, change: () -> T): T {
        val result = runOnUiThread(change)
        mainClock.advanceTimeBy(EARLY_SLIDE_MS)
        onNodeWithText("Leave $outgoing").assertExists("still on its way out")
        return result
    }

    /** Starts to pop screen two, and pushes it again while it slides out. */
    internal fun ComposeUiTest.popAndPushBackMidAnimation() {
        midAnimation(outgoing = "two") { navigator.back() }
        midAnimation(outgoing = "one") { navigator.push(ControlsScreen("two")) }
    }

    private fun ComposeUiTest.finishAnimation() {
        mainClock.autoAdvance = true
        settle()
    }

    /** A detail on the other tab, with the clock stopped. */
    private fun ComposeUiTest.setupDetail() {
        setupShell()
        runOnIdle { navigator.selectTab("other") }
        settle()
        push("detail")
        mainClock.autoAdvance = false
    }

    @Test
    fun `a service clicking a screen's own back button twice pops one screen`() = runComposeUiTest {
        setupStack()
        val client = accessibilityClient()
        val back = runOnUiThread { assertNotNull(client.find("Leave two")) }
        assertTrue(midAnimation(outgoing = "two") { back.click() }, "the first click")

        val second = runOnUiThread { back.click() }
        finishAnimation()

        assertEquals("one", navigator.route.screen?.key)
        assertFalse(second, "the second click")
    }

    @Test
    fun `a service cannot click a control on a tab that is being left`() = runComposeUiTest {
        setupDetail()
        val client = accessibilityClient()
        val held = runOnUiThread { listOf("Leave detail", "Count on detail").map { assertNotNull(client.find(it)) } }
        midAnimation(outgoing = "detail") { navigator.selectTab("home") }

        val clicked = runOnUiThread { held.map { it.click() } }
        val found = runOnUiThread { client.find("Count on detail") }
        finishAnimation()

        assertEquals(0, outerBacks)
        assertEquals(emptyList(), clicks)
        assertEquals(listOf(false, false), clicked)
        assertNull(found, "a control of the tab being left")
    }

    @Test
    fun `a service can click a tab brought back while it was being left`() = runComposeUiTest {
        setupDetail()
        val client = accessibilityClient()
        val before = runOnUiThread { client.texts() }
        midAnimation(outgoing = "detail") { navigator.selectTab("home") }
        midAnimation(outgoing = "home") { navigator.selectTab("other") }

        assertTrue(runOnUiThread { assertNotNull(client.find("Count on detail")).click() }, "during the switch")
        finishAnimation()

        assertTrue(runOnUiThread { assertNotNull(client.find("Count on detail")).click() }, "after the switch")
        assertEquals(listOf("detail", "detail"), clicks)
        assertEquals(before, runOnUiThread { client.texts() })
    }

    @Test
    fun `a service can click a screen pushed again while its pop still slides`() = runComposeUiTest {
        setupStack()
        val client = accessibilityClient()
        val before = runOnUiThread { client.texts() }
        popAndPushBackMidAnimation()

        assertTrue(runOnUiThread { assertNotNull(client.find("Count on two")).click() }, "during the slide")
        finishAnimation()

        assertTrue(runOnUiThread { assertNotNull(client.find("Count on two")).click() }, "after the slide")
        assertEquals(listOf("two", "two"), clicks)
        assertEquals(before, runOnUiThread { client.texts() })
    }

    @Test
    fun `a service sees all of the screen that is left after a pop`() = runComposeUiTest {
        setupStack()
        val client = accessibilityClient()
        val before = runOnUiThread { client.texts() }
        assertTrue("Count on two" in before, "in $before")
        mainClock.autoAdvance = true
        push("three")
        mainClock.autoAdvance = false
        midAnimation(outgoing = "three") { navigator.back() }
        finishAnimation()

        assertEquals(before, runOnUiThread { client.texts() })
    }
}

private const val EARLY_SLIDE_MS = 48L
