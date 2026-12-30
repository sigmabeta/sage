package net.sigmabeta.sage.testing.uitest

import android.app.Activity
import android.app.KeyguardManager
import android.content.pm.ActivityInfo
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.os.PowerManager
import android.view.WindowManager
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry
import androidx.test.runner.lifecycle.Stage

/**
 * Keeps a device spec's activity awake and in portrait, and restores both afterwards. The phone's own
 * rotation is locked for the whole run instead: see [RotationLock].
 */
internal class DevicePreparation {
    private var preparedActivity: Activity? = null
    private var savedOrientation: Int = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
    private var savedKeepScreenOn: Boolean = false

    /** Fails now, before the scene is hosted, if the device is locked or its screen is off. */
    fun requireReady() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val keyguard = context.getSystemService(KeyguardManager::class.java)
        val power = context.getSystemService(PowerManager::class.java)
        requireDeviceReady(
            keyguardLocked = keyguard?.isKeyguardLocked == true,
            deviceLocked = keyguard?.isDeviceLocked == true,
            interactive = power?.isInteractive != false,
        )
    }

    /** Adds keep-screen-on and portrait to the running test activity, remembering its prior state. */
    fun prepareActivity(): Activity {
        val activity = requireNotNull(currentActivity()) {
            "No test activity is running; cannot keep the screen on or lock it to portrait"
        }
        preparedActivity = activity
        savedOrientation = activity.requestedOrientation
        savedKeepScreenOn =
            (activity.window.attributes.flags and WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) != 0
        onMainThread {
            activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
            activity.window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
        return activity
    }

    /** Restores the activity's prior orientation and keep-screen-on flag, if [prepareActivity] ran. */
    fun restoreActivity() {
        val activity = preparedActivity ?: return
        preparedActivity = null
        onMainThread {
            if (!savedKeepScreenOn) activity.window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            activity.requestedOrientation = savedOrientation
        }
    }
}

/** Fails with a clear message when the device cannot host a UI test. */
internal fun requireDeviceReady(keyguardLocked: Boolean, deviceLocked: Boolean, interactive: Boolean) {
    if (!keyguardLocked && !deviceLocked && interactive) return
    val reason = when {
        keyguardLocked || deviceLocked -> "the device is locked"
        else -> "the screen is off"
    }
    error(
        "Cannot run a UI test: $reason. Unlock the device and keep it awake before starting the run " +
            "(keyguardLocked=$keyguardLocked, deviceLocked=$deviceLocked, interactive=$interactive).",
    )
}

/** Runs [block] on the main thread, at once if already there. */
internal fun <T> onMainThread(block: () -> T): T {
    if (Looper.myLooper() == Looper.getMainLooper()) return block()
    var result: Result<T>? = null
    InstrumentationRegistry.getInstrumentation().runOnMainSync { result = runCatching(block) }
    return requireNotNull(result).getOrThrow()
}

/** The instrumented test's current activity, or null when none is alive yet. */
internal fun currentActivity(): Activity? = onMainThread {
    val monitor = ActivityLifecycleMonitorRegistry.getInstance()
    monitor.getActivitiesInStage(Stage.RESUMED).firstOrNull()
        ?: monitor.getActivitiesInStage(Stage.STARTED).firstOrNull()
}

/** Runs an instrumentation shell command and returns its trimmed stdout. */
internal fun shellCommand(command: String): String {
    val output = InstrumentationRegistry.getInstrumentation().uiAutomation.executeShellCommand(command)
    return ParcelFileDescriptor.AutoCloseInputStream(output).bufferedReader().use { it.readText() }.trim()
}
