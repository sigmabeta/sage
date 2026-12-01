package net.sigmabeta.sage.testing.screenshot

import app.cash.paparazzi.Snapshot
import app.cash.paparazzi.TestName
import org.junit.runner.Description
import org.junit.runner.Request
import java.util.Date
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * A golden's file name is built by Paparazzi from the test's package, class and method, and the
 * parameter label. These tests read the names JUnit gives a [ScreenshotTest] subclass, run them
 * through Paparazzi's own name function and compare the result with literals in the shape of the
 * goldens apps have recorded, so an extraction cannot rename a golden unnoticed.
 */
class ScreenshotTestNamesTest {
    private fun leaves(description: Description): List<Description> =
        if (description.children.isEmpty()) listOf(description) else description.children.flatMap(::leaves)

    private fun goldenName(test: Description): String {
        val className = test.className
        val testName = TestName(
            packageName = className.substringBeforeLast('.', ""),
            className = className.substringAfterLast('.'),
            methodName = test.methodName,
        )
        val snapshot = Snapshot(name = null, testName = testName, timestamp = Date(0), tags = emptyList(), file = null)
        val toFileName = Class.forName("app.cash.paparazzi.SnapshotKt")
            .getMethod("toFileName", Snapshot::class.java, String::class.java, String::class.java)
        return toFileName.invoke(null, snapshot, "_", "png") as String
    }

    private fun namesOf(testClass: Class<*>): List<String> =
        leaves(Request.aClass(testClass).runner.description).map(::goldenName)

    @Test
    fun aSubclassRunsEachTestOnceForEveryDeviceInTheMatrix() {
        assertEquals(2 * ScreenshotDevices.matrix.size, namesOf(SampleScreenshots::class.java).size)
    }

    @Test
    fun goldenNamesKeepThePackageTheClassTheMethodAndTheDeviceLabel() {
        val names = namesOf(SampleScreenshots::class.java).toSet()
        val prefix = "net.sigmabeta.sage.testing.screenshot_SampleScreenshots"

        listOf(
            "${prefix}_home[Beeg_Phone_(Dark)_1440x3120].png",
            "${prefix}_home[Small_Tablet_(Light)_1200x1920].png",
            "${prefix}_homeLoading[Square_Tablet_(Dark)_1024x768].png",
            "${prefix}_homeLoading[Mid_Phone_(Light)_1080x2400].png",
        ).forEach { assertTrue(it in names, "$it is not among $names") }
    }

    @Test
    fun aSubclassMayReplaceTheDeviceList() {
        val names = namesOf(LandscapeSampleScreenshots::class.java)

        assertEquals(ScreenshotDevices.matrix.size, names.size)
        assertTrue(
            "net.sigmabeta.sage.testing.screenshot_LandscapeSampleScreenshots_wide" +
                "[Mid_Phone_(Dark)_(Landscape)_1080x2400].png" in names,
            names.toString(),
        )
    }
}
