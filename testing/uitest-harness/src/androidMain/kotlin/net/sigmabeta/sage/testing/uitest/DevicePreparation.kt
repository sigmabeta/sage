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

private const val AUTO_ROTATE_SETTING = "accelerometer_rotation"
private const val USER_ROTATION_SETTING = "user_rotation"

/**
 * Keeps a device spec's activity awake and in portrait, and the device's rotation settings locked
 * to portrait for the run, restoring everything afterwards.
 */
internal class DevicePreparation {
    private var savedAutoRotate: String? = null
    private var savedUserRotation: String? = null
    private var rotationLocked = false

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

    /** Disables auto-rotate and pins user rotation to 0, remembering what to restore. */
    fun lockRotation() {
        savedAutoRotate = readSystemSetting(AUTO_ROTATE_SETTING)
        savedUserRotation = readSystemSetting(USER_ROTATION_SETTING)
        rotationLocked = true
        writeSystemSetting(AUTO_ROTATE_SETTING, "0")
        writeSystemSetting(USER_ROTATION_SETTING, "0")
    }

    /** Restores the saved auto-rotate and user-rotation values, if [lockRotation] ran. */
    fun restoreRotation() {
        if (!rotationLocked) return
        rotationLocked = false
        val user = runCatching<Unit> { writeSystemSetting(USER_ROTATION_SETTING, savedUserRotation) }
        val auto = runCatching<Unit> { writeSystemSetting(AUTO_ROTATE_SETTING, savedAutoRotate) }
        val failure = user.exceptionOrNull()
        if (failure != null) {
            auto.exceptionOrNull()?.takeIf { it !== failure }?.let(failure::addSuppressed)
            throw failure
        }
        auto.getOrThrow()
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

/** Reads a system setting, treating `null` and blank as absent. */
internal fun readSystemSetting(key: String): String? =
    shellCommand("settings get system $key")
        .lineSequence()
        .firstOrNull()
        ?.trim()
        ?.takeIf { it.isNotEmpty() && it != "null" }

/** Writes a system setting, or deletes it when [value] is null. */
internal fun writeSystemSetting(key: String, value: String?) {
    val command = if (value == null) {
        "settings delete system $key"
    } else {
        "settings put system $key $value"
    }
    shellCommand(command)
}
