package net.sigmabeta.sage.ui.composables.preview

import net.sigmabeta.sage.testing.screenshot.ScreenshotDevices
import net.sigmabeta.sage.testing.screenshot.ScreenshotTest
import org.junit.Test
import org.junit.runners.Parameterized

class RowScreenshots : ScreenshotTest() {
    @Test
    fun pageRows() = snapshot { PageRows() }

    @Test
    fun pageRowsFocused() = snapshot { PageRowsFocused() }

    @Test
    fun pageRowsLoading() = snapshot { PageRowsLoading() }

    @Test
    fun pageRowsLargeText() = snapshot { PageRowsLargeText() }

    @Test
    fun checkboxCaptions() = snapshot { CheckboxCaptions() }

    companion object {
        /** A phone, and a tablet on which a row is wider than 600 dp. */
        private val devices = listOf("Small Phone", "Square Tablet")

        @JvmStatic
        @Parameterized.Parameters(name = ScreenshotDevices.SUFFIX_TESTNAME)
        fun devices(): Iterable<Array<Any>> =
            ScreenshotDevices.matrix.filter { row -> devices.any { row[1].toString().startsWith(it) } }
    }
}
