package net.sigmabeta.sage.testing.uitest

import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.runComposeUiTest
import androidx.test.platform.app.InstrumentationRegistry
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

@Suppress("DEPRECATION") // first-generation runComposeUiTest, which does not queue the content's coroutines
@OptIn(ExperimentalTestApi::class)
internal actual fun runUiTestScene(config: UiTestConfig, block: suspend ComposeUiTest.() -> Unit) {
    val preparation = DevicePreparation()
    preparation.requireReady()
    val outcome = runCatching {
        preparation.lockRotation()
        runComposeUiTest(effectContext = MainThreadTestDispatcher()) {
            preparation.prepareActivity()
            val body = runCatching<Unit> { block(this) }
            val activityCleanup = runCatching<Unit> { preparation.restoreActivity() }
            val bodyFailure = body.exceptionOrNull()
            if (bodyFailure != null) {
                activityCleanup.exceptionOrNull()?.takeIf { it !== bodyFailure }?.let(bodyFailure::addSuppressed)
                throw bodyFailure
            }
            activityCleanup.getOrThrow()
        }
    }
    val rotationCleanup = runCatching<Unit> { preparation.restoreRotation() }
    val failure = outcome.exceptionOrNull()
    if (failure != null) {
        rotationCleanup.exceptionOrNull()?.takeIf { it !== failure }?.let(failure::addSuppressed)
        throw failure
    }
    rotationCleanup.getOrThrow()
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
