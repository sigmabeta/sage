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

    @Test
    fun `a run that executed a test passes`() {
        val dir = resultsDir()
        dir.write(
            "TEST-device.xml",
            """
            <?xml version='1.0' encoding='UTF-8' ?>
            <testsuites tests="1" failures="0" errors="0" skipped="0">
              <testsuite name="com.example.FooTest" tests="1" failures="0" errors="0" skipped="0">
                <testcase name="passes" classname="com.example.FooTest" time="0.1" />
              </testsuite>
            </testsuites>
            """.trimIndent(),
        )

        assertNull(connectedDeviceTestFailure(":app:connectedDebugAndroidTest", dir, hasTests = true))
    }

    @Test
    fun `a module with no device tests passes`() {
        val dir = resultsDir()

        assertNull(connectedDeviceTestFailure(":app:connectedDebugAndroidTest", dir, hasTests = false))
    }

    @Test
    fun `a run whose result files report zero tests fails and names the task and causes`() {
        val dir = resultsDir()
        dir.write(
            "TEST-device.xml",
            """
            <?xml version='1.0' encoding='UTF-8' ?>
            <testsuites tests="0" failures="0" errors="0" skipped="0" time="0.000" />
            """.trimIndent(),
        )

        val message = assertNotNull(
            connectedDeviceTestFailure(":testing:perfbench-device:connectedAndroidDeviceTest", dir, hasTests = true),
        )
        assertTrue(":testing:perfbench-device:connectedAndroidDeviceTest" in message, message)
        assertTrue("zero" in message.lowercase() || "ran no" in message, message)
        assertTrue("install" in message.lowercase(), message)
        assertTrue("filter" in message.lowercase(), message)
    }

    @Test
    fun `a run with no result files fails when the module has device tests`() {
        val dir = resultsDir()

        assertNotNull(connectedDeviceTestFailure(":app:connectedDebugAndroidTest", dir, hasTests = true))
    }

    @Test
    fun `tests that were all skipped count as no test run`() {
        val dir = resultsDir()
        dir.write(
            "TEST-device.xml",
            """
            <testsuite name="com.example.FooTest" tests="2" skipped="2" failures="0" errors="0" />
            """.trimIndent(),
        )

        assertNotNull(connectedDeviceTestFailure(":app:connectedDebugAndroidTest", dir, hasTests = true))
    }

    @Test
    fun `results from several devices add up`() {
        val dir = resultsDir()
        dir.write(
            "device1/TEST-device1.xml",
            """<testsuites tests="1" skipped="1"><testsuite name="A" tests="1" skipped="1" /></testsuites>""",
        )
        dir.write(
            "device2/TEST-device2.xml",
            """<testsuites tests="1" skipped="0"><testsuite name="B" tests="1" skipped="0" /></testsuites>""",
        )

        assertNull(connectedDeviceTestFailure(":app:connectedDebugAndroidTest", dir, hasTests = true))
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
