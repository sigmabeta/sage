// AGP 9.5.3 marks DeviceProviderInstrumentTestTask deprecated, but it is still the task every connected
// Android test runs through (classic and KMP) and AGP exposes no replacement to configure yet.
@file:Suppress("DEPRECATION")

package net.sigmabeta.sage.plugins.components

import com.android.build.gradle.internal.tasks.DeviceProviderInstrumentTestTask
import org.gradle.api.Action
import org.gradle.api.Describable
import org.gradle.api.GradleException
import org.gradle.api.Project
import org.gradle.api.Task
import org.gradle.kotlin.dsl.withType
import java.io.File

/**
 * Makes every connected device test task fail when any device that has a result file reported no test.
 *
 * AGP 9.5.3's `DeviceProviderInstrumentTestTask` treats a run as passing when the new test engine writes
 * `test-result-exit-code.txt` as `0`, which it does even when installing the test APK failed (the engine logs
 * `AndroidTestRunner failed`, writes an empty `test-result.pb` and a JUnit report with zero tests), and when
 * an instrumentation filter matched no test. The task then reports BUILD SUCCESSFUL with no test run.
 *
 * AGP writes one `TEST-<device>.xml` per device that produced a result, including a zero-test file for a
 * device whose test APK failed to install, and clears the results directory before each run. This check reads
 * each file on its own: every device that has a result file must report at least one test (skipped tests
 * count, because the engine found and started them, so an all-skipped device logs a warning instead of
 * failing), and a device whose file reports zero tests fails the task with a message naming every failing
 * device. A phone AGP skips as incompatible may leave no result file and is not checked. A task with no
 * device test classes is left alone: AGP already skips it with "No tests found, nothing to do." and writes
 * no results. A filter that matches nothing in one module therefore fails that module with that message
 * instead of passing silently.
 *
 * This relies on AGP's internal task and `TestData.hasTests`, the same check the task itself uses to decide
 * whether to run.
 */
internal fun Project.failOnEmptyConnectedDeviceTests() {
    tasks.withType<DeviceProviderInstrumentTestTask>().configureEach {
        doLast(CheckConnectedDeviceTestsAction)
    }
}

/** The task action [failOnEmptyConnectedDeviceTests] adds, named so a wiring test can find it. */
internal object CheckConnectedDeviceTestsAction : Action<Task>, Describable {
    override fun getDisplayName(): String = "check connected device tests ran"

    override fun execute(task: Task) {
        val deviceTask = task as DeviceProviderInstrumentTestTask
        val hasTests = deviceTask.testData.get()
            .hasTests(deviceTask.classes, deviceTask.rClasses, deviceTask.buildConfigClasses)
            .get()
        val inspection = inspectConnectedDeviceTests(deviceTask.path, deviceTask.resultsDir.get().asFile, hasTests)
        inspection.warnings.forEach { deviceTask.logger.warn(it) }
        if (inspection.failure != null) throw GradleException(inspection.failure)
    }
}

internal data class DeviceTestCounts(val tests: Int = 0, val skipped: Int = 0)

internal data class DeviceTestRun(val device: String, val counts: DeviceTestCounts)

internal data class DeviceTestInspection(val failure: String?, val warnings: List<String>)

private val suiteTag = Regex("""<testsuite\b([^>]*)>""")
private val suitesTag = Regex("""<testsuites\b([^>]*)>""")
private val testsAttr = Regex("""\btests\s*=\s*["'](\d+)["']""")
private val skippedAttr = Regex("""\bskipped\s*=\s*["'](\d+)["']""")

private const val NO_TEST_CAUSES =
    "The test APK may have failed to install (look for an install error above), the instrumentation filter " +
        "matched no tests, more shards were requested than there are tests, or @SdkSuppress/@RequiresDevice " +
        "removed every test on that device."

/**
 * The failure and warnings for one connected device test task. [hasTests] is AGP's own check that the
 * module has device test classes. Every device that has a JUnit result file must report at least one test;
 * a device that reported only skipped tests passes with a warning naming it.
 */
internal fun inspectConnectedDeviceTests(
    taskPath: String,
    resultsDir: File,
    hasTests: Boolean,
): DeviceTestInspection {
    if (!hasTests) return DeviceTestInspection(failure = null, warnings = emptyList())
    val runs = deviceTestRuns(resultsDir)
    if (runs.isEmpty()) {
        return DeviceTestInspection(
            failure = "$taskPath ran no device tests: no JUnit result files were written in $resultsDir. " +
                NO_TEST_CAUSES,
            warnings = emptyList(),
        )
    }
    val warnings = runs
        .filter { it.counts.tests > 0 && it.counts.skipped == it.counts.tests }
        .map { "$taskPath: all ${it.counts.tests} tests on '${it.device}' were skipped" }
    val missing = runs.filter { it.counts.tests == 0 }
    if (missing.isEmpty()) return DeviceTestInspection(failure = null, warnings = warnings)
    val devices = missing.joinToString { "'${it.device}'" }
    val noun = if (missing.size == 1) "device" else "devices"
    return DeviceTestInspection(
        failure = "$taskPath ran no device tests on $noun $devices: their JUnit results report zero tests in " +
            "$resultsDir. $NO_TEST_CAUSES",
        warnings = warnings,
    )
}

/** Reads each `TEST-*.xml` under [resultsDir] on its own; AGP writes one per device. */
private fun deviceTestRuns(resultsDir: File): List<DeviceTestRun> {
    if (!resultsDir.isDirectory) return emptyList()
    return resultsDir.walkTopDown()
        .filter { it.isFile && it.name.startsWith("TEST-") && it.extension == "xml" }
        .sortedBy { it.name }
        .map { file -> DeviceTestRun(deviceName(file), parseDeviceTestXml(file.readText())) }
        .toList()
}

private fun deviceName(file: File): String =
    file.name.removePrefix("TEST-").removeSuffix(".xml").ifBlank { file.name }

/**
 * Reads the `tests` and `skipped` counts from one JUnit XML file: sums its `<testsuite>` elements, or
 * reads the root `<testsuites>` when it has no suites (which is what AGP writes for an empty run).
 */
internal fun parseDeviceTestXml(xml: String): DeviceTestCounts {
    val suites = suiteTag.findAll(xml).map { it.groupValues[1] }.toList()
    val attributes = if (suites.isNotEmpty()) suites else listOfNotNull(suitesTag.find(xml)?.groupValues?.get(1))
    return attributes.fold(DeviceTestCounts()) { acc, attrs ->
        DeviceTestCounts(
            tests = acc.tests + (testsAttr.find(attrs)?.groupValues?.get(1)?.toIntOrNull() ?: 0),
            skipped = acc.skipped + (skippedAttr.find(attrs)?.groupValues?.get(1)?.toIntOrNull() ?: 0),
        )
    }
}
