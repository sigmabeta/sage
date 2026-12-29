// AGP 9.5.3 marks DeviceProviderInstrumentTestTask deprecated, but it is still the task every connected
// Android test runs through (classic and KMP) and AGP exposes no replacement to configure yet.
@file:Suppress("DEPRECATION")

package net.sigmabeta.sage.plugins.components

import com.android.build.gradle.internal.tasks.DeviceProviderInstrumentTestTask
import org.gradle.api.GradleException
import org.gradle.api.Project
import org.gradle.kotlin.dsl.withType
import java.io.File

/**
 * Makes every connected device test task fail when it succeeds without running a test.
 *
 * AGP 9.5.3's `DeviceProviderInstrumentTestTask` treats a run as passing when the new test engine writes
 * `test-result-exit-code.txt` as `0`, which it does even when installing the test APK failed (the engine logs
 * `AndroidTestRunner failed`, writes an empty `test-result.pb` and a JUnit report with zero tests), and when
 * an instrumentation filter matched no test. The task then reports BUILD SUCCESSFUL with no test run.
 *
 * A task whose module has no device test classes is left alone: AGP already skips it with
 * "No tests found, nothing to do." and writes no results. When the module does have device tests, the
 * JUnit XML under the task's results directory must report at least one executed test; otherwise the task
 * fails with a message naming the task and the likely cause. A filter that matches nothing in one module
 * therefore fails that module with that message instead of passing silently.
 *
 * This relies on AGP's internal task and `TestData.hasTests`, the same check the task itself uses to decide
 * whether to run.
 */
internal fun Project.failOnEmptyConnectedDeviceTests() {
    tasks.withType<DeviceProviderInstrumentTestTask>().configureEach {
        doLast {
            val task = this as DeviceProviderInstrumentTestTask
            val hasTests = task.testData.get()
                .hasTests(task.classes, task.rClasses, task.buildConfigClasses)
                .get()
            val message = connectedDeviceTestFailure(task.path, task.resultsDir.get().asFile, hasTests)
            if (message != null) throw GradleException(message)
        }
    }
}

internal data class DeviceTestCounts(val tests: Int = 0, val skipped: Int = 0) {
    val executed: Int get() = tests - skipped
}

private data class DeviceTestRun(val counts: DeviceTestCounts, val files: Int)

private val suiteTag = Regex("""<testsuite\b([^>]*)>""")
private val suitesTag = Regex("""<testsuites\b([^>]*)>""")
private val testsAttr = Regex("""\btests\s*=\s*["'](\d+)["']""")
private val skippedAttr = Regex("""\bskipped\s*=\s*["'](\d+)["']""")

/**
 * The reason a connected device test task must fail, or null when it executed at least one test or its
 * module has no device tests. [hasTests] is AGP's own check that the module has device test classes.
 */
internal fun connectedDeviceTestFailure(taskPath: String, resultsDir: File, hasTests: Boolean): String? {
    if (!hasTests) return null
    val run = deviceTestRun(resultsDir)
    if (run.counts.executed > 0) return null
    val detail = when {
        run.files == 0 -> "no JUnit result files were written"
        run.counts.tests == 0 -> "its JUnit results report zero tests"
        else -> "its JUnit results report ${run.counts.tests} tests, all skipped"
    }
    return "$taskPath ran no device tests: $detail in $resultsDir. The test APK may have failed to install " +
        "(look for an install error above), or the instrumentation filter matched no tests."
}

/** Counts the tests in every `TEST-*.xml` under [resultsDir], across all devices. */
private fun deviceTestRun(resultsDir: File): DeviceTestRun {
    if (!resultsDir.isDirectory) return DeviceTestRun(DeviceTestCounts(), 0)
    val files = resultsDir.walkTopDown()
        .filter { it.isFile && it.name.startsWith("TEST-") && it.extension == "xml" }
        .toList()
    val counts = files.fold(DeviceTestCounts()) { acc, file ->
        val parsed = parseDeviceTestXml(file.readText())
        DeviceTestCounts(tests = acc.tests + parsed.tests, skipped = acc.skipped + parsed.skipped)
    }
    return DeviceTestRun(counts, files.size)
}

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
