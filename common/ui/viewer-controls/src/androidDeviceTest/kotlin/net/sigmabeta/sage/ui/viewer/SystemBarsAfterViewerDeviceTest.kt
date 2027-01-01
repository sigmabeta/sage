package net.sigmabeta.sage.ui.viewer

import android.content.Intent
import android.content.pm.ActivityInfo
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.view.KeyEvent
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.After
import org.junit.Before
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The system bars of the screen after a viewer, for each way out of one whose bars had hidden. They must
 * show, and no input may hide them or only peek at them: the window must no longer ask for hidden bars.
 */
class SystemBarsAfterViewerDeviceTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private lateinit var activity: ViewerShellActivity

    @Before
    fun openViewer() {
        val intent = Intent(instrumentation.targetContext, ViewerShellActivity::class.java)
        activity = instrumentation.startActivitySync(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            as ViewerShellActivity
        instrumentation.waitForIdleSync()
        onMain { openViewer("viewer") }
        assertTrue(barsBecome(shown = false), "the viewer should hide the bars")
    }

    @After
    fun close() = onMain { finish() }

    @Test
    fun backShowsTheBars() = leaveBy { onMain { navigator.back() } }

    @Test
    fun backWhileTheBarsArePeekedAtShowsThem() = leaveBy {
        peek()
        onMain { navigator.back() }
    }

    @Test
    fun backJustAfterATapShowsTheBars() = leaveBy {
        tap()
        onMain { navigator.back() }
    }

    @Test
    fun aScreenOverTheViewerShowsTheBars() = leaveBy { onMain { openPlain("details") } }

    @Test
    fun anotherTabShowsTheBars() = leaveBy { onMain { navigator.selectTab(ViewerShellActivity.OTHER) } }

    @Test
    fun backFromTwoViewersShowsTheBars() = leaveBy {
        onMain { openViewer("second") }
        assertTrue(barsBecome(shown = true), "the second viewer should open with its bars")
        assertTrue(barsBecome(shown = false), "the second viewer should hide the bars")
        onMain {
            navigator.back()
            navigator.back()
        }
    }

    @Test
    fun backAsTheWindowTurnsShowsTheBars() = leaveBy {
        onMain {
            requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
            navigator.back()
        }
    }

    @Test
    fun backBelowADialogShowsTheBars() = leaveBy {
        onMain { isDialogShown = true }
        SystemClock.sleep(SETTLE_MS)
        onMain {
            navigator.back()
            isDialogShown = false
        }
    }

    @Test
    fun backInTheBackgroundShowsTheBarsOnReturn() = leaveBy {
        shell("input keyevent ${KeyEvent.KEYCODE_HOME}")
        SystemClock.sleep(SETTLE_MS)
        onMain { navigator.back() }
        val component = "${activity.packageName}/${ViewerShellActivity::class.java.name}"
        shell("am start --activity-reorder-to-front -n $component")
    }

    /** Takes the way out [leave], then checks the bars at rest and after input. */
    private fun leaveBy(leave: () -> Unit) {
        leave()
        SystemClock.sleep(SETTLE_MS)
        assertTrue(barsBecome(shown = true), "the bars should show after the viewer")
        assertEquals(emptyList(), hiddenBarRequests(), "the window still asks for hidden bars")

        tap()
        val end = SystemClock.uptimeMillis() + AFTER_INPUT_MS
        while (SystemClock.uptimeMillis() < end) assertTrue(barsAreShown(), "input hid the bars")
    }

    /** What the window manager has on the window's bars. It says nothing of bars that are to be shown. */
    private fun hiddenBarRequests(): List<String> = shell("dumpsys window windows").split("Window #")
        .filter { ViewerShellActivity::class.java.name in it.substringBefore('\n') }
        .flatMap { it.lines() }
        .filter { "non-default-visibility" in it }

    private fun barsBecome(shown: Boolean): Boolean {
        val deadline = SystemClock.uptimeMillis() + TIMEOUT_MS
        while (SystemClock.uptimeMillis() < deadline) {
            if (barsAreShown() == shown) return true
            SystemClock.sleep(POLL_MS)
        }
        return false
    }

    private fun barsAreShown(): Boolean {
        var shown = false
        onMain {
            shown = ViewCompat.getRootWindowInsets(window.decorView)
                ?.isVisible(WindowInsetsCompat.Type.statusBars()) == true
        }
        return shown
    }

    private fun tap() = with(activity.window.decorView) { shell("input tap ${width / 2} ${height / 2}") }

    /** A swipe from the top edge. */
    private fun peek() = with(activity.window.decorView) {
        shell("input swipe ${width / 2} 2 ${width / 2} ${height / 2} 120")
    }

    private fun onMain(block: ViewerShellActivity.() -> Unit) = instrumentation.runOnMainSync { activity.block() }

    /** Runs [command] as adb's shell does, until it has ended. */
    private fun shell(command: String): String {
        val output = instrumentation.uiAutomation.executeShellCommand(command)
        return ParcelFileDescriptor.AutoCloseInputStream(output).bufferedReader().use { it.readText() }
    }

    private companion object {
        /** Past the exit slide and the system's own animation, short of a viewer's timer. */
        const val SETTLE_MS = 1_000L
        const val AFTER_INPUT_MS = 2_500L
        const val TIMEOUT_MS = 5_000L
        const val POLL_MS = 50L
    }
}
