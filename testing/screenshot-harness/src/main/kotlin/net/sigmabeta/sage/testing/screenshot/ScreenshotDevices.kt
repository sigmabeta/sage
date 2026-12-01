package net.sigmabeta.sage.testing.screenshot

import app.cash.paparazzi.DeviceConfig
import com.android.resources.Density
import com.android.resources.NightMode
import net.sigmabeta.sage.list.WidthClass
import kotlin.math.round

/**
 * The Paparazzi device matrix a screenshot test class runs every `@Test` against.
 *
 * Each row is a JUnit parameter set: `[DeviceConfig, category, width, height]`, with the width and
 * height as text because they are only read by [SUFFIX_TESTNAME]. The matrix is six devices in light,
 * then the same six in dark, so one `@Test` records twelve goldens.
 *
 * The parameter label is part of every golden's file name. Changing a category, a size or the order
 * of words in [SUFFIX_TESTNAME] renames every golden.
 */
object ScreenshotDevices {
    /** The JUnit `Parameterized` name pattern: category, then width and height, e.g. `Mid Phone (Dark) 1080x2400`. */
    const val SUFFIX_TESTNAME = "{1} {2}x{3}"

    private const val LIGHT = "(Light)"
    private const val DARK = "(Dark)"

    private val devices: List<Pair<String, DeviceConfig>> = listOf(
        "Small Tablet" to DeviceConfig.NEXUS_7,
        "Beeg Tablet" to DeviceConfig.NEXUS_10,
        "Square Tablet" to DeviceConfig.NEXUS_10.copy(
            screenHeight = 768,
            screenWidth = 1024,
            density = Density.MEDIUM,
        ),
        "Small Phone" to DeviceConfig.NEXUS_4,
        "Mid Phone" to DeviceConfig.PIXEL_6,
        "Beeg Phone" to DeviceConfig.PIXEL_6_PRO,
    )

    /** Every device in light, then every device in dark. */
    val matrix: List<Array<Any>> = devices.map { (category, config) ->
        row(config.copy(nightMode = NightMode.NOTNIGHT), "$category $LIGHT", config)
    } + devices.map { (category, config) ->
        row(config.copy(nightMode = NightMode.NIGHT), "$category $DARK", config)
    }

    /**
     * Every row of this matrix again, with [suffix] added to its category and [transform] applied to its
     * config. For a test class that needs more than light and dark, such as an orientation: label
     * `Mid Phone (Light)` with suffix `(Landscape)` becomes `Mid Phone (Light) (Landscape)`.
     */
    fun List<Array<Any>>.variant(suffix: String, transform: (DeviceConfig) -> DeviceConfig): List<Array<Any>> =
        map { row ->
            val config = transform(row[CONFIG_INDEX] as DeviceConfig)
            arrayOf(config, "${row[CATEGORY_INDEX]} $suffix", row[WIDTH_INDEX], row[HEIGHT_INDEX])
        }

    private fun row(config: DeviceConfig, category: String, sized: DeviceConfig): Array<Any> =
        arrayOf(config, category, sized.screenWidth.toString(), sized.screenHeight.toString())

    private const val CONFIG_INDEX = 0
    private const val CATEGORY_INDEX = 1
    private const val WIDTH_INDEX = 2
    private const val HEIGHT_INDEX = 3
}

/**
 * The width class of a device: its pixel width in dp, rounded to a whole dp, through
 * [WidthClass.fromDp]. Orientation is not applied, so a landscape copy of a phone keeps its portrait
 * width, as the recorded goldens expect.
 */
fun DeviceConfig.toWidthClass(): WidthClass {
    val scalingFactor = density.dpiValue.toFloat() / BASELINE_DPI
    return WidthClass.fromDp(round(screenWidth / scalingFactor).toInt())
}

private const val BASELINE_DPI = 160
