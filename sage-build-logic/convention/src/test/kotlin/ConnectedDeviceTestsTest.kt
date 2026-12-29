package net.sigmabeta.sage.plugins.components

import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ConnectedDeviceTestsTest {
    private fun resultsDir(): File = Files.createTempDirectory("device-test-results").toFile().also { it.deleteOnExit() }

    private fun File.write(path: String, xml: String) {
        File(this, path).apply { parentFile.mkdirs() }.writeText(xml)
    }

    private fun inspect(dir: File, hasTests: Boolean = true): DeviceTestInspection =
        inspectConnectedDeviceTests(":app:connectedDebugAndroidTest", dir, hasTests)

    @Test
    fun `a run that reported a test passes`() {
        val dir = resultsDir()
        dir.write(
            "TEST-GM1911 - 17.xml",
            """
            <?xml version='1.0' encoding='UTF-8' ?>
            <testsuites tests="1" failures="0" errors="0" skipped="0">
              <testsuite name="com.example.FooTest" tests="1" failures="0" errors="0" skipped="0">
                <testcase name="passes" classname="com.example.FooTest" time="0.1" />
              </testsuite>
            </testsuites>
            """.trimIndent(),
        )

        val inspection = inspect(dir)

        assertNull(inspection.failure)
        assertTrue(inspection.warnings.isEmpty(), inspection.warnings.toString())
    }

    @Test
    fun `a module with no device tests passes`() {
        val dir = resultsDir()

        val inspection = inspect(dir, hasTests = false)

        assertNull(inspection.failure)
        assertTrue(inspection.warnings.isEmpty(), inspection.warnings.toString())
    }

    @Test
    fun `a device whose result file reports zero tests fails and names the task, device and causes`() {
        val dir = resultsDir()
        dir.write(
            "TEST-Pixel 6a - 17.xml",
            """
            <?xml version='1.0' encoding='UTF-8' ?>
            <testsuites tests="0" failures="0" errors="0" skipped="0" time="0.000" />
            """.trimIndent(),
        )

        val message = assertNotNull(
            inspectConnectedDeviceTests(
                ":testing:perfbench-device:connectedAndroidDeviceTest",
                dir,
                hasTests = true,
            ).failure,
        )
        assertTrue(":testing:perfbench-device:connectedAndroidDeviceTest" in message, message)
        assertTrue("Pixel 6a - 17" in message, message)
        assertTrue("zero" in message.lowercase() || "ran no" in message, message)
        assertTrue("install" in message.lowercase(), message)
        assertTrue("filter" in message.lowercase(), message)
    }

    @Test
    fun `a run with no result files fails when the module has device tests`() {
        val dir = resultsDir()

        assertNotNull(inspect(dir).failure)
    }

    @Test
    fun `one device that ran no test fails the run even when another passed`() {
        val dir = resultsDir()
        dir.write(
            "TEST-GM1911 - 17.xml",
            """<testsuites tests="1" skipped="0"><testsuite name="A" tests="1" skipped="0" /></testsuites>""",
        )
        dir.write(
            "TEST-Pixel 6a - 17.xml",
            """<testsuites tests="0" failures="0" errors="0" skipped="0" />""",
        )

        val message = assertNotNull(inspect(dir).failure)

        assertTrue("Pixel 6a - 17" in message, message)
        assertTrue("GM1911 - 17" !in message, message)
    }

    @Test
    fun `the message names every device that ran no test`() {
        val dir = resultsDir()
        dir.write("TEST-GM1911 - 17.xml", """<testsuites tests="0" failures="0" errors="0" skipped="0" />""")
        dir.write("TEST-Pixel 6a - 17.xml", """<testsuites tests="0" failures="0" errors="0" skipped="0" />""")

        val message = assertNotNull(inspect(dir).failure)

        assertTrue("GM1911 - 17" in message, message)
        assertTrue("Pixel 6a - 17" in message, message)
    }

    @Test
    fun `tests that were all skipped pass with a warning naming the device`() {
        val dir = resultsDir()
        dir.write(
            "TEST-Pixel 6a - 17.xml",
            """
            <testsuite name="com.example.FooTest" tests="2" skipped="2" failures="0" errors="0" />
            """.trimIndent(),
        )

        val inspection = inspect(dir)

        assertNull(inspection.failure)
        val warning = inspection.warnings.single()
        assertTrue("Pixel 6a - 17" in warning, warning)
        assertTrue("skipped" in warning, warning)
        assertTrue("2" in warning, warning)
    }

    @Test
    fun `some skipped tests do not warn`() {
        val dir = resultsDir()
        dir.write(
            "TEST-Pixel 6a - 17.xml",
            """<testsuite name="com.example.FooTest" tests="2" skipped="1" failures="0" errors="0" />""",
        )

        val inspection = inspect(dir)

        assertNull(inspection.failure)
        assertTrue(inspection.warnings.isEmpty(), inspection.warnings.toString())
    }

    @Test
    fun `all tests skipped on one device warns only for that device`() {
        val dir = resultsDir()
        dir.write(
            "TEST-GM1911 - 17.xml",
            """<testsuite name="A" tests="1" skipped="0" failures="0" errors="0" />""",
        )
        dir.write(
            "TEST-Pixel 6a - 17.xml",
            """<testsuite name="B" tests="1" skipped="1" failures="0" errors="0" />""",
        )

        val inspection = inspect(dir)

        assertNull(inspection.failure)
        val warning = inspection.warnings.single()
        assertTrue("Pixel 6a - 17" in warning, warning)
        assertTrue("GM1911 - 17" !in warning, warning)
    }

    @Test
    fun `the parser reads tests and skipped from the root testsuites element`() {
        assertEquals(
            DeviceTestCounts(tests = 0, skipped = 0),
            parseDeviceTestXml("""<testsuites tests="0" failures="0" errors="0" skipped="0" />"""),
        )
        assertEquals(
            DeviceTestCounts(tests = 3, skipped = 1),
            parseDeviceTestXml("""<testsuites tests="3" skipped="1"><testsuite name="A" tests="3" skipped="1" /></testsuites>"""),
        )
    }
}
