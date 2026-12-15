package net.sigmabeta.sage.testing.screenshot

import androidx.compose.runtime.Composable
import app.cash.paparazzi.DeviceConfig
import app.cash.paparazzi.Paparazzi
import net.sigmabeta.sage.list.WidthClass
import org.junit.Rule
import org.junit.runner.RunWith
import org.junit.runners.Parameterized

/**
 * Base class for a Paparazzi test class that snapshots each screen state on every device in
 * [ScreenshotDevices.matrix]:
 *
 * ```kotlin
 * class HomeScreenshots : ScreenshotTest() {
 *     @Test
 *     fun home() = snapshot { Home(widthClass) }
 * }
 * ```
 *
 * Paparazzi names each golden from the subclass's package, its simple name, the test method and the
 * device label (`<package>_<Class>_<method>[<label>].png`), so renaming any of those renames the
 * golden. The subclass keeps the name its goldens already carry; this class contributes only the
 * label, through [ScreenshotDevices.SUFFIX_TESTNAME].
 *
 * A subclass that needs another device list declares its own companion function named [devices] with the
 * same `@JvmStatic @Parameterized.Parameters(name = ScreenshotDevices.SUFFIX_TESTNAME)` annotations; it
 * hides this one. Every row must have the four columns of [ScreenshotDevices.matrix].
 */
@RunWith(Parameterized::class)
abstract class ScreenshotTest {
    // JUnit injects these fields (they must be public and non-final); the last three feed only the label.
    @Parameterized.Parameter(PARAM_CONFIG)
    lateinit var deviceConfig: DeviceConfig

    @Parameterized.Parameter(PARAM_CATEGORY)
    lateinit var category: String

    @Parameterized.Parameter(PARAM_WIDTH)
    lateinit var width: String

    @Parameterized.Parameter(PARAM_HEIGHT)
    lateinit var height: String

    @get:Rule
    val paparazzi = Paparazzi()

    /** The width class of the device this run renders on. */
    val widthClass: WidthClass
        get() = deviceConfig.toWidthClass()

    /**
     * An app-supplied wrapper around every snapshot this class takes. It wraps the `snapshot`
     * content outermost, outside the preview's own theme; override it to apply app state to every
     * golden. The default, [NoPreviewWrapper], adds nothing, so existing goldens do not change.
     */
    open val wrapper: PreviewWrapper
        get() = NoPreviewWrapper

    /** Renders [content] on this run's device and compares it with, or records, the golden. */
    fun snapshot(content: @Composable () -> Unit) {
        paparazzi.unsafeUpdateConfig(deviceConfig = deviceConfig)
        val wrapped = snapshotContent(wrapper, content)
        paparazzi.snapshot { wrapped() }
    }

    companion object {
        @JvmStatic
        @Parameterized.Parameters(name = ScreenshotDevices.SUFFIX_TESTNAME)
        fun devices(): Iterable<Array<Any>> = ScreenshotDevices.matrix
    }
}

/**
 * The composable [ScreenshotTest.snapshot] hands to Paparazzi: the test [wrapper] around [content].
 * Separate from Paparazzi so the wrapper's placement can be tested without rendering.
 */
internal fun snapshotContent(
    wrapper: PreviewWrapper,
    content: @Composable () -> Unit,
): @Composable () -> Unit = { wrapper(content) }

// Column positions in a row of ScreenshotDevices.matrix.
private const val PARAM_CONFIG = 0
private const val PARAM_CATEGORY = 1
private const val PARAM_WIDTH = 2
private const val PARAM_HEIGHT = 3
