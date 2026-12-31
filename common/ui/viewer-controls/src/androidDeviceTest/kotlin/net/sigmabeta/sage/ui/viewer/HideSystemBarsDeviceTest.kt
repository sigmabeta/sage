@file:OptIn(ExperimentalTestApi::class)

package net.sigmabeta.sage.ui.viewer

import android.app.Activity
import androidx.activity.compose.LocalActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.ComposeTimeoutException
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Two viewers composed in one window, as while one opens over the other, on a real window's bars. */
class HideSystemBarsDeviceTest {
    private var activity: Activity? = null
    private var firstShown by mutableStateOf(false)
    private var secondShown by mutableStateOf(false)

    private fun ComposeUiTest.setUp() {
        setContent {
            activity = LocalActivity.current
            if (firstShown) HideSystemBars()
            if (secondShown) HideSystemBars()
        }
        assertTrue(barsBecome(visible = true), "the status bar should show before a viewer opens")
    }

    /** Whether the status bar becomes [visible] before the time is up; the system moves it in its own time. */
    @Suppress("SwallowedException") // Running out of time is the answer false.
    private fun ComposeUiTest.barsBecome(visible: Boolean): Boolean = try {
        waitUntil(timeoutMillis = BARS_TIMEOUT_MS) { runOnUiThread { statusBarIsVisible() } == visible }
        true
    } catch (timeout: ComposeTimeoutException) {
        false
    }

    private fun statusBarIsVisible(): Boolean? = activity?.window?.decorView
        ?.let(ViewCompat::getRootWindowInsets)
        ?.isVisible(WindowInsetsCompat.Type.statusBars())

    private fun ComposeUiTest.openBoth() {
        runOnIdle { firstShown = true }
        assertTrue(barsBecome(visible = false), "the first viewer should hide the bars")
        runOnIdle { secondShown = true }
        waitForIdle()
    }

    @Test
    fun `the bars stay hidden when the viewer underneath goes and return after the other`() = runComposeUiTest {
        setUp()
        openBoth()

        runOnIdle { firstShown = false }
        assertFalse(barsBecome(visible = true), "the closed viewer showed the bars over the open one")

        runOnIdle { secondShown = false }
        assertTrue(barsBecome(visible = true), "the bars should return after the last viewer")
    }

    @Test
    fun `the bars stay hidden when the viewer on top goes first`() = runComposeUiTest {
        setUp()
        openBoth()

        runOnIdle { secondShown = false }
        assertFalse(barsBecome(visible = true), "the closed viewer showed the bars over the open one")

        runOnIdle { firstShown = false }
        assertTrue(barsBecome(visible = true), "the bars should return after the last viewer")
    }

    private companion object {
        const val BARS_TIMEOUT_MS = 3_000L
    }
}
