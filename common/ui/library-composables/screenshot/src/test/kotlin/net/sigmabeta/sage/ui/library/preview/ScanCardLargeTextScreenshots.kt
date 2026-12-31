package net.sigmabeta.sage.ui.library.preview

import net.sigmabeta.sage.testing.screenshot.ScreenshotDevices
import net.sigmabeta.sage.testing.screenshot.ScreenshotDevices.variant
import net.sigmabeta.sage.testing.screenshot.ScreenshotTest
import org.junit.Test
import org.junit.runners.Parameterized

/**
 * The scan card on a phone at Android's largest font size, where the heading's words must stay whole. The size is the
 * device's own, as Android scales large text less than small text and an overridden `Density` doesn't.
 */
class ScanCardLargeTextScreenshots : ScreenshotTest() {
    @Test
    fun scanCardLongNames() = snapshot { ScanCardLongNames() }

    companion object {
        private const val LARGEST_FONT_SCALE = 2f

        @JvmStatic
        @Parameterized.Parameters(name = ScreenshotDevices.SUFFIX_TESTNAME)
        fun devices(): Iterable<Array<Any>> = ScreenshotDevices.matrix
            .filter { (_, category) -> (category as String).startsWith("Mid Phone") }
            .variant("(Large Text)") { it.copy(fontScale = LARGEST_FONT_SCALE) }
    }
}
