package net.sigmabeta.sage.testing.uitest

import android.content.pm.ActivityInfo
import android.os.SystemClock
import android.view.WindowManager
import net.sigmabeta.sage.list.WidthClass
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** Device only: preparation, the rotation lock, fail-fast on a locked device and real-window width. */
class DevicePrepTest {
    @Test
    fun keepsScreenOnAndPortrait() {
        var portrait = false
        var keepScreenOn = false
        Run().host {
            val activity = assertNotNull(currentActivity())
            onMainThread {
                portrait = activity.requestedOrientation == ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
                keepScreenOn =
                    (activity.window.attributes.flags and WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) != 0
            }
        }

        assertTrue(portrait, "test activity was not locked to portrait")
        assertTrue(keepScreenOn, "test activity did not keep the screen on")
    }

    @Test
    fun rotationStaysLockedBetweenSpecs() {
        var during: RotationSettings? = null
        Run().host { during = DeviceRotation.read() }
        assertEquals(RotationLock.LOCKED, during)
        assertEquals(RotationLock.LOCKED, DeviceRotation.read())
        assertNotNull(DeviceRotation.readNote())

        Run().failing(AssertionError("expected failure"))
        assertEquals(RotationLock.LOCKED, DeviceRotation.read())
    }

    @Test
    fun aSpecAfterOneThatRotatedThePhoneStartsInPortrait() {
        Run().host { DeviceRotation.write(RotationSettings(autoRotate = "0", userRotation = "1")) }

        var during: RotationSettings? = null
        Run().host { during = DeviceRotation.read() }
        assertEquals(RotationLock.LOCKED, during)
    }

    /** With a directory for the process, as this one cannot outlive itself to look, and a note of its own. */
    @Test
    fun thePhoneRestoresTheSettingsOnceTheProcessIsGone() {
        deviceRotationLock.lock()
        val process = "/data/local/tmp/sage_uitest_process"
        val note = "sage_uitest_test_rotation"
        val own = RotationSettings(autoRotate = "1", userRotation = "2")
        shellCommand("mkdir -p $process")
        try {
            DeviceRotation.arrangeRestore(own, process, note)
            assertEquals(own, parseRotationNote(shellCommand("settings get global $note")))
            shellCommand("rmdir $process")

            val deadline = SystemClock.uptimeMillis() + RESTORE_TIMEOUT_MS
            while (shellCommand("settings get global $note") != "null") {
                assertTrue(SystemClock.uptimeMillis() < deadline, "the note is still there")
                SystemClock.sleep(POLL_MS)
            }
            assertEquals(own, DeviceRotation.read())
        } finally {
            shellCommand("rm -rf $process")
            shellCommand("settings delete global $note")
            deviceRotationLock.lock()
        }
    }

    @Test
    fun aLockedOrSleepingDeviceFailsWithAClearMessage() {
        val states = listOf(
            Triple(true, false, true),
            Triple(false, true, true),
            Triple(false, false, false),
        )
        for ((keyguardLocked, deviceLocked, interactive) in states) {
            val thrown = assertFailsWith<IllegalStateException> {
                requireDeviceReady(keyguardLocked, deviceLocked, interactive)
            }
            val message = thrown.message.orEmpty()
            assertTrue(message.contains("Cannot run a UI test"), message)
            assertTrue(message.contains("locked") || message.contains("screen is off"), message)
            assertFalse(message.contains("No compose hierarchies"), message)
        }
        requireDeviceReady(keyguardLocked = false, deviceLocked = false, interactive = true)
    }

    @Test
    fun layoutWidthComesFromTheRealWindow() {
        val run = Run()
        run.host {
            val activity = assertNotNull(currentActivity())
            val expected = onMainThread {
                val density = activity.resources.displayMetrics.density.takeIf { it > 0f } ?: 1f
                val widthPx = activity.window.decorView.width.takeIf { it > 0 }
                    ?: activity.resources.displayMetrics.widthPixels
                widthPx / density
            }
            assertEquals(expected, layoutWidthDp, TOLERANCE)
            assertEquals(WidthClass.fromDp(expected), layoutWidthClass)
        }
    }

    private companion object {
        const val TOLERANCE = 0.01f
        const val RESTORE_TIMEOUT_MS = 15_000L
        const val POLL_MS = 200L
    }
}
