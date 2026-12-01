package net.sigmabeta.sage.testing.screenshot

import app.cash.paparazzi.DeviceConfig
import com.android.resources.NightMode
import net.sigmabeta.sage.list.WidthClass
import kotlin.test.Test
import kotlin.test.assertEquals

class ScreenshotDevicesTest {
    /** Every parameter label the matrix has produced for a recorded golden, in matrix order. */
    private val expectedLabels = listOf(
        "Small Tablet (Light) 1200x1920",
        "Beeg Tablet (Light) 2560x1600",
        "Square Tablet (Light) 1024x768",
        "Small Phone (Light) 768x1280",
        "Mid Phone (Light) 1080x2400",
        "Beeg Phone (Light) 1440x3120",
        "Small Tablet (Dark) 1200x1920",
        "Beeg Tablet (Dark) 2560x1600",
        "Square Tablet (Dark) 1024x768",
        "Small Phone (Dark) 768x1280",
        "Mid Phone (Dark) 1080x2400",
        "Beeg Phone (Dark) 1440x3120",
    )

    private fun label(row: Array<Any>) = "${row[1]} ${row[2]}x${row[3]}"

    @Test
    fun theMatrixIsSixDevicesInLightThenDark() {
        assertEquals(expectedLabels, ScreenshotDevices.matrix.map(::label))
    }

    @Test
    fun theTestNameSuffixPutsCategoryAndSizeInEachParameterLabel() {
        assertEquals("{1} {2}x{3}", ScreenshotDevices.SUFFIX_TESTNAME)
    }

    @Test
    fun lightRowsAreNotNightAndDarkRowsAreNight() {
        ScreenshotDevices.matrix.forEach { row ->
            val config = row[0] as DeviceConfig
            val expected = if ((row[1] as String).contains("(Dark)")) NightMode.NIGHT else NightMode.NOTNIGHT
            assertEquals(expected, config.nightMode, label(row))
        }
    }

    @Test
    fun theSizeColumnsAreTheConfigsPixelSize() {
        ScreenshotDevices.matrix.forEach { row ->
            val config = row[0] as DeviceConfig
            assertEquals(config.screenWidth.toString(), row[2])
            assertEquals(config.screenHeight.toString(), row[3])
        }
    }

    @Test
    fun widthClassByDeviceFollowsTheDpBreakpoints() {
        val byLabel = ScreenshotDevices.matrix.associate { label(it) to (it[0] as DeviceConfig).toWidthClass() }
        assertEquals(WidthClass.MEDIUM, byLabel["Small Tablet (Light) 1200x1920"]) // 1200 px at 320 dpi = 600 dp
        assertEquals(WidthClass.EXPANDED, byLabel["Beeg Tablet (Light) 2560x1600"]) // 1280 dp
        assertEquals(WidthClass.EXPANDED, byLabel["Square Tablet (Light) 1024x768"]) // 1024 px at 160 dpi
        assertEquals(WidthClass.COMPACT, byLabel["Small Phone (Light) 768x1280"]) // 384 dp
        assertEquals(WidthClass.COMPACT, byLabel["Mid Phone (Dark) 1080x2400"])
        assertEquals(WidthClass.COMPACT, byLabel["Beeg Phone (Dark) 1440x3120"])
    }
}
