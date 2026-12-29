package net.sigmabeta.sage.testing.uitest

import android.content.pm.ActivityInfo
import android.view.WindowManager
import net.sigmabeta.sage.list.WidthClass
import org.junit.runner.Result
import org.junit.runner.notification.RunListener
import java.util.ServiceLoader
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Device only: preparation, the rotation lock, fail-fast on a locked device and real-window width. */
class DevicePrepTest {
    /** Runs [block] as if no spec had run yet on a phone set to [own], then puts its real settings back. */
    private fun withOwnRotation(own: RotationSettings, block: () -> Unit) {
        deviceRotationLock.restore()
        val real = DeviceRotation.read()
        try {
            DeviceRotation.write(own)
            block()
        } finally {
            deviceRotationLock.restore()
            DeviceRotation.write(real)
        }
    }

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
    fun rotationStaysLockedBetweenSpecsAndIsRestoredWhenTheRunEnds() {
        val own = RotationSettings(autoRotate = "1", userRotation = "2")
        withOwnRotation(own) {
            var during: RotationSettings? = null
            Run().host { during = DeviceRotation.read() }
            assertEquals(RotationLock.LOCKED, during)
            assertEquals(RotationLock.LOCKED, DeviceRotation.read())
            assertEquals("1,2", DeviceRotation.readNote())

            Run().failing(AssertionError("expected failure"))
            assertEquals(RotationLock.LOCKED, DeviceRotation.read())

            endRun()
            assertEquals(own, DeviceRotation.read())
            assertNull(DeviceRotation.readNote())
        }
    }

    @Test
    fun aSpecAfterOneThatRotatedThePhoneStartsInPortrait() {
        withOwnRotation(RotationSettings(autoRotate = "1", userRotation = "0")) {
            Run().host { DeviceRotation.write(RotationSettings(autoRotate = "0", userRotation = "1")) }

            var during: RotationSettings? = null
            Run().host { during = DeviceRotation.read() }
            assertEquals(RotationLock.LOCKED, during)
        }
    }

    /** Ends the run for the listener the runner itself finds, which must be there without a declaration. */
    private fun endRun() {
        val listeners = ServiceLoader.load(RunListener::class.java).filterIsInstance<RotationRestorer>()
        assertEquals(1, listeners.size, "the runner finds no RotationRestorer, or several")
        listeners.single().testRunFinished(Result())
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
    }
}
