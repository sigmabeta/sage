package net.sigmabeta.sage.ui.library.preview

import net.sigmabeta.sage.testing.screenshot.ScreenshotDevices
import net.sigmabeta.sage.testing.screenshot.ScreenshotDevices.variant
import net.sigmabeta.sage.testing.screenshot.ScreenshotTest
import org.junit.Test
import org.junit.runners.Parameterized

/** The scan card on the smallest phone at Android's largest font size, where it has the least room. */
class ScanShelfLargeTextScreenshots : ScreenshotTest() {
    @Test
    fun scanShelfPages() = snapshot { ScanShelfPages() }

    @Test
    fun scanShelfPagesComplete() = snapshot { ScanShelfPagesComplete() }

    @Test
    fun scanShelfOneLongName() = snapshot { ScanShelfOneLongName() }

    companion object {
        private const val LARGEST_FONT_SCALE = 2f

        @JvmStatic
        @Parameterized.Parameters(name = ScreenshotDevices.SUFFIX_TESTNAME)
        fun devices(): Iterable<Array<Any>> = ScreenshotDevices.matrix
            .filter { (_, category) -> (category as String).startsWith("Small Phone") }
            .variant("(Large Text)") { it.copy(fontScale = LARGEST_FONT_SCALE) }
    }
}
