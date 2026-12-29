package net.sigmabeta.sage.perfbench.device

import android.content.Context
import android.os.Build
import android.os.PowerManager
import android.util.Log
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.UiDevice
import java.io.File
import kotlinx.serialization.encodeToString
import net.sigmabeta.sage.perfbench.DeviceEnvironment
import net.sigmabeta.sage.perfbench.PerfResult
import net.sigmabeta.sage.perfbench.PerfbenchJson
import net.sigmabeta.sage.perfbench.axisResultFileName
import net.sigmabeta.sage.perfbench.romFromLineageVersion

private const val NANOS_PER_MILLI = 1_000_000L

/** Nanoseconds since [startNanos], in milliseconds. */
internal fun elapsedMillis(startNanos: Long): Long = (System.nanoTime() - startNanos) / NANOS_PER_MILLI

/**
 * Turns the screen on and dismisses a swipe-only keyguard. A phone that went back to sleep between
 * runs would otherwise show its lock screen, and a deep link launched behind it never reaches its
 * landing. A secured lock screen cannot be dismissed from here and still fails the landing wait,
 * with the window dump showing the lock screen.
 */
fun wakeScreen(device: UiDevice) {
    device.wakeUp()
    device.executeShellCommand("wm dismiss-keyguard")
}

/**
 * Turns auto-rotate off and pins the display to its natural (portrait) rotation, after waking the
 * screen. Scenarios drive portrait layouts; a phone left on its side would measure the landscape
 * layout instead.
 *
 * This holds the lock for the length of the test, even when a run starts straight from Gradle. It
 * cannot make the lock outlast the test: when UiAutomation disconnects it restores the rotation
 * state it saw at connect. A device script (or any unattended runner) therefore locks the phone from the
 * host before the instrumentation starts. Only a UI test that ended just before can still turn auto-rotate
 * back on, when the phone restores its own rotation: `device-common.sh` waits for that before it locks. Call
 * this in each Scenario's setup, before the launch.
 */
fun lockPortrait(device: UiDevice) {
    wakeScreen(device)
    device.executeShellCommand("settings put system accelerometer_rotation 0")
    device.executeShellCommand("settings put system user_rotation 0")
}

/** The device facts a fingerprint records, probed from the benchmark process. */
fun probeEnvironment(targetPackage: String): DeviceEnvironment {
    val context = InstrumentationRegistry.getInstrumentation().targetContext
    return DeviceEnvironment(
        manufacturer = Build.MANUFACTURER,
        model = Build.MODEL,
        androidBuild = Build.FINGERPRINT,
        abi = Build.SUPPORTED_ABIS.firstOrNull() ?: UNKNOWN,
        thermalStatus = thermalStatusLabel(context),
        appVersion = appVersion(context, targetPackage),
        androidRelease = Build.VERSION.RELEASE,
        rom = romLabel(),
    )
}

/**
 * The custom ROM label, read from `ro.lineage.version` through the shell once per run. An app
 * cannot read that property directly, and an unreadable or odd value must leave [DeviceEnvironment.rom]
 * unset rather than fail the benchmark.
 */
private fun romLabel(): String? = runCatching {
    val device = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
    romFromLineageVersion(device.executeShellCommand("getprop ro.lineage.version"))
}.getOrNull()

/** The app's versionName, so a result is visibly tied to the build it measured. */
@Suppress("DEPRECATION")
private fun appVersion(context: Context, targetPackage: String): String =
    runCatching { context.packageManager.getPackageInfo(targetPackage, 0).versionName }.getOrNull() ?: UNKNOWN

/** The platform thermal-status label, or `"unknown"` on API levels that cannot report it. */
private fun thermalStatusLabel(context: Context): String {
    val powerManager = context.getSystemService(PowerManager::class.java)
    return if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q || powerManager == null) {
        UNKNOWN
    } else {
        thermalStatusName(powerManager.currentThermalStatus)
    }
}

/** The directory AGP pulls additional test output from, falling back to app files when unset. */
private fun resultsOutputDir(): File {
    val additional = InstrumentationRegistry.getArguments().getString("additionalTestOutputDir")
    return if (additional != null) {
        File(additional)
    } else {
        File(InstrumentationRegistry.getInstrumentation().targetContext.filesDir, "perfbench")
    }.apply { mkdirs() }
}

/** A file in the additional-test-output directory AGP pulls. Returns a path even before the file exists. */
fun artifactFile(fileName: String): File = File(resultsOutputDir(), fileName)

/**
 * Writes [result] as `results-<axis>.json`, one file per axis it carries, into the additional test
 * output directory. Fixture hash and provenance are whatever [result] holds.
 *
 * Every test in a run writes into the same directory, so each axis goes to its own file rather than
 * a shared `results.json`.
 */
fun writeResult(result: PerfResult) {
    result.axes.forEach { (axis, axisResult) ->
        val perAxis = result.copy(axes = mapOf(axis to axisResult))
        artifactFile(axisResultFileName(axis)).writeText(PerfbenchJson.encodeToString(perAxis))
    }
}

internal fun failureScreenshotName(name: String): String = "failure-$name.png"

/** Keeps what the device showed — a screenshot and the window dump — under `failure-<name>.{png,xml}`. */
fun keepFailureArtifacts(device: UiDevice, name: String) {
    // Best effort: a capture that fails must not hide the failure being recorded, so each result is dropped.
    // The in-process dump does not depend on the uiautomator shell tool being able to reach the window.
    val _ = runCatching { device.dumpWindowHierarchy(artifactFile("failure-$name.xml")) }
    val _ = runCatching { device.takeScreenshot(artifactFile(failureScreenshotName(name))) }
}

internal fun logInfo(message: String) {
    Log.i(LOG_TAG, message)
}
