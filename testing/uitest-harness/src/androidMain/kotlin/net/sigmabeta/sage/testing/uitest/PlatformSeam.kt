package net.sigmabeta.sage.testing.uitest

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
