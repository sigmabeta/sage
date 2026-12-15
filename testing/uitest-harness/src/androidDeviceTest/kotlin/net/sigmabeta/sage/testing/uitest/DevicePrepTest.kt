package net.sigmabeta.sage.testing.uitest

import android.content.pm.ActivityInfo
import android.view.WindowManager
import net.sigmabeta.sage.list.WidthClass
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** Device only: preparation, rotation restore, fail-fast on a locked device and real-window width. */
class DevicePrepTest {
    private val autoRotate = "accelerometer_rotation"
    private val userRotation = "user_rotation"

    private fun withRotationSettings(auto: String, user: String, block: () -> Unit) {
        val savedAuto = readSystemSetting(autoRotate)
        val savedUser = readSystemSetting(userRotation)
        try {
            writeSystemSetting(autoRotate, auto)
            writeSystemSetting(userRotation, user)
            block()
        } finally {
            writeSystemSetting(userRotation, savedUser)
            writeSystemSetting(autoRotate, savedAuto)
        }
    }

    @Test
    fun keepsScreenOnAndPortraitAndRestoresRotationSettings() {
        withRotationSettings("1", "2") {
            val run = Run()
            var autoDuring: String? = null
            var userDuring: String? = null
            var portrait = false
            var keepScreenOn = false
            run.host {
                autoDuring = readSystemSetting(autoRotate)
                userDuring = readSystemSetting(userRotation)
                val activity = assertNotNull(currentActivity())
                onMainThread {
                    portrait = activity.requestedOrientation == ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
                    keepScreenOn =
                        (activity.window.attributes.flags and WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) != 0
                }
            }

            assertEquals("0", autoDuring)
            assertEquals("0", userDuring)
            assertTrue(portrait, "test activity was not locked to portrait")
            assertTrue(keepScreenOn, "test activity did not keep the screen on")
            assertEquals("1", readSystemSetting(autoRotate))
            assertEquals("2", readSystemSetting(userRotation))
        }
    }

    @Test
    fun restoresRotationSettingsWhenSpecFails() {
        withRotationSettings("1", "2") {
            val run = Run()
            run.failing(AssertionError("expected failure"))

            assertEquals("1", readSystemSetting(autoRotate))
            assertEquals("2", readSystemSetting(userRotation))
        }
    }

    @Test
    fun restoresRotationSettingsBetweenSpecs() {
        withRotationSettings("1", "2") {
            val run = Run()
            run.host {
                assertEquals("0", readSystemSetting(autoRotate))
                assertEquals("0", readSystemSetting(userRotation))
            }
            assertEquals("1", readSystemSetting(autoRotate))
            assertEquals("2", readSystemSetting(userRotation))

            writeSystemSetting(autoRotate, "0")
            writeSystemSetting(userRotation, "3")
            run.host {
                assertEquals("0", readSystemSetting(autoRotate))
                assertEquals("0", readSystemSetting(userRotation))
            }
            assertEquals("0", readSystemSetting(autoRotate))
            assertEquals("3", readSystemSetting(userRotation))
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
    }
}
