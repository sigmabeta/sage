package net.sigmabeta.sage.ui.tabshell

import android.accessibilityservice.AccessibilityServiceInfo
import android.view.accessibility.AccessibilityManager
import android.view.accessibility.AccessibilityNodeInfo
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.semantics.getAllSemanticsNodes
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.runner.RunWith
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** [ServiceClickSpec] through the view's node provider, which Android calls for a service. */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class ServiceClickDeviceTest : ServiceClickSpec() {
    override fun ComposeUiTest.accessibilityClient(): AccessibilityClient = nodeProviderClient()

    private fun ComposeUiTest.nodeProviderClient() =
        NodeProviderClient(onRoot().fetchSemanticsNode().root as ViewRootForTest)

    @Test
    fun accessibilityFocusOnAScreenThatSlidesOutCanMoveToTheScreenShown() = withTouchExploration {
        runComposeUiTest {
            setupStack()
            val client = nodeProviderClient()
            runOnUiThread {
                assertTrue(client.focus("Leave two"), "focus before the pop")
                assertEquals("Leave two", client.focusedText())
            }
            midAnimation(outgoing = "two") { assertNotNull(client.find("Leave two")).click() }

            runOnUiThread {
                assertNull(client.focusedText(), "focus on the outgoing screen")
                assertTrue(client.focus("Leave one"), "focus on the screen shown")
            }
            mainClock.autoAdvance = true
            settle()
            assertEquals("Leave one", runOnUiThread { client.focusedText() })
        }
    }

    @Test
    fun accessibilityFocusCanReturnToAScreenPushedAgainWhileItsPopSlides() = withTouchExploration {
        runComposeUiTest {
            setupStack()
            val client = nodeProviderClient()
            runOnUiThread { assertTrue(client.focus("Leave two"), "focus before the pop") }
            popAndPushBackMidAnimation()

            runOnUiThread { assertTrue(client.focus("Count on two"), "focus on the screen shown again") }
            mainClock.autoAdvance = true
            settle()
            assertEquals("Count on two", runOnUiThread { client.focusedText() })
        }
    }

    /** Runs [block] with touch exploration on, as TalkBack has it: without it Compose refuses the focus. */
    private fun withTouchExploration(block: () -> Unit) {
        val automation = InstrumentationRegistry.getInstrumentation().uiAutomation
        val manager = InstrumentationRegistry.getInstrumentation().targetContext
            .getSystemService(AccessibilityManager::class.java)
        val flag = AccessibilityServiceInfo.FLAG_REQUEST_TOUCH_EXPLORATION_MODE

        /** Returns whether the change arrived in time. */
        fun set(enabled: Boolean): Boolean {
            val changed = CountDownLatch(1)
            val listener = AccessibilityManager.TouchExplorationStateChangeListener {
                if (it == enabled) changed.countDown()
            }
            manager.addTouchExplorationStateChangeListener(listener)
            automation.serviceInfo = automation.serviceInfo.apply {
                flags = if (enabled) flags or flag else flags and flag.inv()
            }
            if (manager.isTouchExplorationEnabled == enabled) changed.countDown()
            val arrived = changed.await(STATE_CHANGE_TIMEOUT_S, TimeUnit.SECONDS)
            manager.removeTouchExplorationStateChangeListener(listener)
            return arrived
        }

        try {
            assertTrue(set(true), "touch exploration turns on")
            block()
        } finally {
            // Not asserted, so that it cannot hide a failure above.
            set(false)
        }
    }
}

private const val STATE_CHANGE_TIMEOUT_S = 10L

private class NodeProviderClient(private val root: ViewRootForTest) : AccessibilityClient {
    private val provider get() = root.view.accessibilityNodeProvider

    /** The text of each node the provider gives a service, by the id it is asked for with. */
    private fun textsById(): Map<Int, String> =
        root.semanticsOwner.getAllSemanticsNodes(mergingEnabled = false)
            .mapNotNull { node -> textOf(provider.createAccessibilityNodeInfo(node.id))?.let { node.id to it } }
            .toMap()

    private fun textOf(info: AccessibilityNodeInfo?): String? = info?.text?.toString()

    private fun idOf(text: String): Int? = textsById().entries.firstOrNull { it.value == text }?.key

    override fun texts(): List<String> = textsById().values.toList()

    override fun find(text: String): AccessibilityClient.Control? = idOf(text)?.let { id ->
        AccessibilityClient.Control { provider.performAction(id, AccessibilityNodeInfo.ACTION_CLICK, null) }
    }

    fun focus(text: String): Boolean = provider.performAction(
        checkNotNull(idOf(text)) { "$text is not in the tree" },
        AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS,
        null,
    )

    fun focusedText(): String? = textOf(provider.findFocus(AccessibilityNodeInfo.FOCUS_ACCESSIBILITY))
}
