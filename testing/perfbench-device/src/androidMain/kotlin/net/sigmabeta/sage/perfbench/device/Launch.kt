package net.sigmabeta.sage.perfbench.device

import androidx.benchmark.macro.MacrobenchmarkScope

/**
 * Starts [app] at [start] the way every measured launch does, and fails at once when `am` reports an
 * error instead of leaving a landing wait to time out. A seed that needs the app running (to sign in,
 * say) uses this too, so it launches exactly as the Scenarios do.
 *
 * The screen is woken first: a phone that went back to sleep behind the lock screen never reaches a
 * landing.
 */
fun MacrobenchmarkScope.launchChecked(app: BenchApp, start: StartPoint) {
    wakeScreen(device)
    val output = device.executeShellCommand(app.launchCommand(start))
    logInfo("$BENCH_LABEL launch ${start.label} output=${output.trim()}")
    launchFailure(output)?.let { error("Launching '${start.label}' failed: $it") }
}
