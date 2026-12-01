package net.sigmabeta.sage.testing.screenshot

import androidx.compose.material3.Text
import org.junit.Test

/**
 * A screenshot test class as an app writes it: no constructor, one `@Test` per state. Abstract so that
 * Gradle does not run it (Paparazzi needs its Gradle plugin's environment, which this module does not
 * apply); the names tests only read the descriptions JUnit builds for it.
 */
abstract class SampleScreenshots : ScreenshotTest() {
    @Test
    fun home() = snapshot { Text("home $widthClass") }

    @Test
    fun homeLoading() = snapshot { Text("loading") }
}
