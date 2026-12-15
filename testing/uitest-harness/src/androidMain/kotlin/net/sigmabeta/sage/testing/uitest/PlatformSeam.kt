package net.sigmabeta.sage.testing.uitest

import android.app.Activity
import android.os.Looper
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.runComposeUiTest
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry
import androidx.test.runner.lifecycle.Stage
import java.io.File

/** AGP pulls `additionalTestOutputDir` back to the host; external files survive the run for an `adb pull`. */
internal actual fun platformArtifactDir(): File? {
    val pulledBack = InstrumentationRegistry.getArguments().getString("additionalTestOutputDir")
    if (pulledBack != null) return File(pulledBack)

    val context = InstrumentationRegistry.getInstrumentation().targetContext
    return context.getExternalFilesDir(null)?.let { File(it, "uitest-failures") }
}

/** The device run is its own process, so the host's values arrive as instrumentation arguments. */
internal actual fun platformTestArgument(key: String): String? =
    InstrumentationRegistry.getArguments().getString(key) ?: System.getProperty(key)

@Suppress("DEPRECATION") // first-generation runComposeUiTest, for its unconfined dispatcher
@OptIn(ExperimentalTestApi::class)
internal actual fun runUiTestScene(config: UiTestConfig, block: suspend ComposeUiTest.() -> Unit) {
    runComposeUiTest(block = block)
}

internal actual fun platformLayoutWidthDp(config: UiTestConfig): Float {
    val activity = requireNotNull(currentActivity()) { "No test activity is running to measure the layout width" }
    return onMainThread {
        val density = activity.resources.displayMetrics.density.takeIf { it > 0f } ?: 1f
        val widthPx = activity.window.decorView.width.takeIf { it > 0 }
            ?: activity.resources.displayMetrics.widthPixels
        widthPx / density
    }
}

/** Runs [block] on the main thread, at once if already there. */
internal fun <T> onMainThread(block: () -> T): T {
    if (Looper.myLooper() == Looper.getMainLooper()) return block()
    var result: Result<T>? = null
    InstrumentationRegistry.getInstrumentation().runOnMainSync { result = runCatching(block) }
    return requireNotNull(result).getOrThrow()
}

/** The instrumented test's current activity, or null none is alive yet. */
internal fun currentActivity(): Activity? = onMainThread {
    val monitor = ActivityLifecycleMonitorRegistry.getInstance()
    monitor.getActivitiesInStage(Stage.RESUMED).firstOrNull()
        ?: monitor.getActivitiesInStage(Stage.STARTED).firstOrNull()
}
