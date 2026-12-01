package net.sigmabeta.sage.testing.screenshot

import androidx.compose.material3.Text
import app.cash.paparazzi.DeviceConfig
import com.android.resources.ScreenOrientation
import net.sigmabeta.sage.testing.screenshot.ScreenshotDevices.variant
import org.junit.Test
import org.junit.runners.Parameterized

/**
 * A test class with its own device list, as one that records landscape goldens does. Abstract: see
 * [SampleScreenshots].
 */
abstract class LandscapeSampleScreenshots : ScreenshotTest() {
    @Test
    fun wide() = snapshot { Text("wide") }

    companion object {
        @JvmStatic
        @Parameterized.Parameters(name = ScreenshotDevices.SUFFIX_TESTNAME)
        fun devices(): Iterable<Array<Any>> =
            ScreenshotDevices.matrix.variant("(Landscape)") { it.copy(orientation = ScreenOrientation.LANDSCAPE) }
    }
}
