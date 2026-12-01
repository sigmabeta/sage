package net.sigmabeta.sage.perfbench.device

import android.annotation.SuppressLint
import androidx.benchmark.ExperimentalBenchmarkConfigApi
import androidx.benchmark.macro.CompilationMode
import androidx.benchmark.macro.ExperimentalMetricApi
import androidx.benchmark.macro.FrameTimingMetric
import androidx.benchmark.macro.MacrobenchmarkScope
import androidx.benchmark.macro.StartupMode
import androidx.benchmark.macro.StartupTimingMetric
import androidx.benchmark.macro.TraceSectionMetric
import androidx.benchmark.macro.macrobenchmarkWithStartupMode
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import java.time.OffsetDateTime
import net.sigmabeta.sage.perfbench.DeviceEnvironment
import net.sigmabeta.sage.perfbench.StartupResult
import net.sigmabeta.sage.perfbench.UiResult
import net.sigmabeta.sage.perfbench.axisResultFileName
import net.sigmabeta.sage.perfbench.deviceFingerprint
import net.sigmabeta.sage.perfbench.startupResult
import net.sigmabeta.sage.perfbench.uiResult
import org.junit.Assume

private const val SEED_TIMEOUT_MS = 30_000L

/** How long a startup trace stays open after the content shows; it adds nothing to the measured time. */
private const val TRACE_TAIL_MS = 500L

/**
 * The device-side driver an app's benchmark classes call: one `@Test` per axis, handing it every
 * Scenario of that axis.
 *
 * - The `net.sigmabeta.sage.perfbench.scenario` argument (or its legacy alias `scenario`) limits the
 *   run to one Scenario. A class that owns none of the named id is skipped by JUnit assumption
 *   before any device work; an id nobody knows fails loudly (see [allKnownIds]).
 * - Begin/end progress lines reach logcat (`adb logcat -s SageBench`).
 * - **All or nothing.** `results-<axis>.json` is written only when every selected Scenario
 *   completed. A failed Scenario (including one that did not return to its starting position)
 *   keeps its screenshot and window dump in additional test output; the remaining Scenarios still
 *   run, for diagnostics, but then the test fails and no result file exists, so a device script
 *   sees the device as missing rather than a partial document being recorded as a Baseline.
 */
@SuppressLint("RestrictedApi")
@OptIn(ExperimentalMetricApi::class, ExperimentalBenchmarkConfigApi::class)
class DeviceBench(
    private val app: BenchApp,
    private val testClass: Class<*>,
    private val allKnownIds: Collection<String> = emptyList(),
    private val args: () -> BenchArgs = { BenchArgs.parse(InstrumentationRegistry.getArguments().toStringMap()) },
) {
    private var environment: DeviceEnvironment? = null

    /** Runs the selected `ui` Scenarios and writes `results-ui.json` if all completed. */
    fun ui(specs: List<UiSpec>) =
        axis(AxisAccumulator.UI_AXIS, specs, UiSpec::id, UiSpec::testName) { spec, iterations ->
            measureUi(spec, iterations)
        }.let { results ->
        write(AxisAccumulator.ui(args().iterations).apply { results.forEach(::add) })
    }

    /** Runs the selected `startup` Scenarios and writes `results-startup.json` if all completed. */
    fun startup(specs: List<StartupSpec>) =
        axis(AxisAccumulator.STARTUP_AXIS, specs, StartupSpec::id, StartupSpec::testName) { spec, iterations ->
            measureStartup(spec, iterations)
        }.let { results ->
            write(AxisAccumulator.startup(args().iterations).apply { results.forEach(::add) })
        }

    private fun <T, R> axis(
        axis: String,
        specs: List<T>,
        id: (T) -> String,
        testName: (T) -> String,
        measure: (T, Int) -> R,
    ): List<R> {
        val options = args()
        val selected = when (val selection = selectScenarios(options, specs, id, allKnownIds)) {
            is ScenarioSelection.Run -> selection.items

            // Before any device work: an excluded class must not wake, lock or reinstall anything.
            ScenarioSelection.OtherClass -> {
                Assume.assumeTrue("The selected Scenario belongs to another test class", false)
                emptyList()
            }

            is ScenarioSelection.Unknown -> error(
                "Unknown Scenario id '${selection.id}' (from $SCENARIO_ARG); known: ${selection.known}",
            )
        }
        // Probed before the measured loop, so thermal status is the state at the start of the run.
        environment = probeEnvironment(app.targetPackage)
        // A stale file from an earlier run must not outlive a failing one.
        artifactFile(axisResultFileName(axis)).delete()
        val outcome = runScenarios(selected, id) { spec ->
            scenario(id(spec), testName(spec), axis) { measure(spec, options.iterations) }
        }
        return outcome.completedOrThrow()
    }

    private fun <R> scenario(id: String, testName: String, axis: String, block: () -> R): R {
        val start = System.nanoTime()
        logInfo(beginTestLine(testName))
        try {
            return section(id, "axis" to axis) { block() }
        } catch (@Suppress("TooGenericExceptionCaught") failure: Throwable) {
            // Only for a failure outside the measured blocks, which keep their own (see keepingArtifacts).
            if (!artifactFile(failureScreenshotName(testName)).exists()) {
                keepFailureArtifacts(UiDevice.getInstance(InstrumentationRegistry.getInstrumentation()), testName)
            }
            throw failure
        } finally {
            // From a `finally` so an exception mid-run still emits the end; only a process crash
            // leaves a begin with no matching end.
            logInfo(endTestLine(testName, elapsedMillis(start)))
        }
    }

    /**
     * Runs a setup or measured [block], keeping the screenshot and window dump at the moment it fails:
     * by the time the failure leaves the macrobenchmark call, its teardown has killed the app, and the
     * artifacts would show the launcher.
     */
    private inline fun <T> MacrobenchmarkScope.keepingArtifacts(testName: String, block: () -> T): T =
        try {
            block()
        } catch (@Suppress("TooGenericExceptionCaught") failure: Throwable) {
            keepFailureArtifacts(device, testName)
            throw failure
        }

    private fun write(accumulator: AxisAccumulator<*>) {
        writeResult(
            accumulator.toPerfResult(
                generated = OffsetDateTime.now().toString(),
                machine = deviceFingerprint(checkNotNull(environment)),
                fixtureHash = app.fixtureHash(),
                provenance = app.provenance(),
            ),
        )
    }

    private fun <T> section(name: String, vararg attributes: Pair<String, String>, block: () -> T): T {
        val start = System.nanoTime()
        logInfo(sectionLine("begin", name, attributes.toList(), ms = null))
        return try {
            block()
        } finally {
            logInfo(sectionLine("end", name, attributes.toList(), ms = elapsedMillis(start)))
        }
    }

    private fun measureUi(spec: UiSpec, iterations: Int): UiResult {
        var seeded = false
        val testResult = macrobenchmarkWithStartupMode(
            uniqueName = "${testClass.simpleName}_${spec.testName}",
            className = testClass.name,
            testName = spec.testName,
            packageName = app.targetPackage,
            metrics = listOf(FrameTimingMetric()) +
                spec.traceSections.map { TraceSectionMetric(it, TraceSectionMetric.Mode.Sum) },
            compilationMode = CompilationMode.DEFAULT,
            iterations = iterations,
            experimentalConfig = null,
            startupMode = StartupMode.WARM,
            setupBlock = {
                keepingArtifacts(spec.testName) {
                    lockPortrait(device)
                    pressHome()
                    if (!seeded) {
                        seeded = true
                        seed(spec.seed)
                    }
                    spec.beforeEach?.invoke(this)
                    val gestures = Gestures(this, spec.scrollerFinder)
                    launchChecked(app, spec.start)
                    awaitReady(spec.id, spec.testName, spec.ready, spec.start.label)
                    spec.settleOn?.let { awaitSettled(gestures, it, spec.start.label) }
                    // One unmeasured cycle loads the screen's images, so every measured iteration starts
                    // from the same cache state instead of only the first one paying for the loads.
                    spec.gesture(gestures, spec.warmUpCycles)
                }
            },
        ) {
            keepingArtifacts(spec.testName) {
                spec.gesture(Gestures(this, spec.scrollerFinder), spec.scrollCycles)
            }
        }
        return uiResult(uiMeasurement(spec.id, spec.traceSections, testResult.toRawMetrics()))
    }

    private fun measureStartup(spec: StartupSpec, iterations: Int): StartupResult {
        val mode = when (spec.kind) {
            StartupKind.COLD -> StartupMode.COLD
            StartupKind.WARM -> StartupMode.WARM
        }
        var seeded = false
        val testResult = macrobenchmarkWithStartupMode(
            uniqueName = "${testClass.simpleName}_${spec.testName}",
            className = testClass.name,
            testName = spec.testName,
            packageName = app.targetPackage,
            metrics = listOf(StartupTimingMetric()),
            compilationMode = CompilationMode.DEFAULT,
            iterations = iterations,
            experimentalConfig = null,
            startupMode = mode,
            setupBlock = {
                keepingArtifacts(spec.testName) {
                    lockPortrait(device)
                    if (!seeded) {
                        seeded = true
                        // The compilation reset reinstalls the app (its data goes with it), so anything
                        // the seed stores has to be stored here, after the reset. Then put the app back
                        // in the state the mode asks for: a COLD launch needs a dead process and cold caches.
                        if (spec.seed != null) {
                            seed(spec.seed)
                            if (mode == StartupMode.COLD) {
                                killProcess()
                                dropKernelPageCache()
                            }
                        }
                    }
                    spec.beforeEach?.invoke(this)
                    pressHome()
                }
            },
        ) {
            keepingArtifacts(spec.testName) {
                // The launcher intent plus the app's launch extras: the same launch an unmeasured run makes.
                startActivityAndWait { intent ->
                    app.launchExtras.forEach { (key, value) -> intent.putExtra(key, value) }
                }
                // A blank first frame can let the first content compose after the launch is reported
                // complete. Keep the trace open until it has, or reportFullyDrawn() lands outside the window.
                device.wait(Until.hasObject(spec.awaitContent), spec.awaitContentTimeoutMs)
                // The metric ends at the first frame after reportFullyDrawn(). Content can reach the
                // accessibility tree before that frame ends, so a trace closed at once may not hold it.
                Thread.sleep(TRACE_TAIL_MS)
            }
        }
        return startupResult(startupMeasurement(spec.id, testResult.toRawMetrics()))
    }

    /** Runs a [seed], then waits for its ready signal. */
    private fun MacrobenchmarkScope.seed(seed: Seed?) {
        if (seed == null) return
        wakeScreen(device)
        seed.action(this)
        seed.ready?.let { ready ->
            if (!device.wait(Until.hasObject(ready.landing), maxOf(ready.timeoutMs, SEED_TIMEOUT_MS))) {
                error("The seed step's ready signal never showed (focused package ${device.currentPackageName})")
            }
        }
        device.waitForIdle()
    }

    private fun MacrobenchmarkScope.awaitReady(id: String, testName: String, ready: Ready, where: String) {
        check(device.wait(Until.hasObject(ready.landing), ready.timeoutMs)) {
            "Start '$where' of $id did not land on its content (focused package ${device.currentPackageName})"
        }
        ready.landingGone?.let { gone ->
            check(device.wait(Until.gone(gone), ready.timeoutMs)) {
                "Start '$where' of $id stayed on its previous screen"
            }
        }
        if (ready.needsScrollable) {
            check(device.wait(Until.hasObject(By.scrollable(true)), ready.timeoutMs)) {
                "Screen '$where' of $id exposed no scrollable content"
            }
        }
        ready.until?.let { until ->
            val deadline = System.nanoTime() + ready.timeoutMs * NANOS_PER_MILLI
            while (!until(device)) {
                check(System.nanoTime() < deadline) { "The wait-until condition of $testName never held for $where" }
                Thread.sleep(SettleTracker.SETTLE_POLL_MS)
            }
        }
        device.waitForIdle()
    }

    /**
     * Polls [kind]'s position until a [SettleTracker] reports it held still. Each change seen is
     * logged, so a run shows what was still moving; on a timeout the failure names the last two
     * distinct positions (the caller's failure handling keeps the dump and screenshot).
     */
    private fun awaitSettled(gestures: Gestures, kind: ScrollerKind, where: String) {
        val clockStart = System.nanoTime()
        val tracker = SettleTracker(startMs = 0)
        while (true) {
            val now = elapsedMillis(clockStart)
            val reading = runCatching { gestures.position(kind) }.getOrNull()
            val step = tracker.observe(now, reading)
            step.change?.let { logInfo("$BENCH_LABEL settle $where $it") }
            when (val state = step.state) {
                SettleState.Settled -> return

                SettleState.Waiting -> Thread.sleep(SettleTracker.SETTLE_POLL_MS)

                is SettleState.TimedOut -> error(
                    "Screen '$where' kept changing for ${SettleTracker.SETTLE_TIMEOUT_MS} ms and never " +
                        "held still for ${SettleTracker.SETTLE_QUIET_MS} ms: " +
                        if (state.last != null && state.previous != null) {
                            positionDiff(state.previous, state.last)
                        } else {
                            "no readable position"
                        },
                )
            }
        }
    }

    private companion object {
        const val NANOS_PER_MILLI = 1_000_000L
    }
}

private fun android.os.Bundle.toStringMap(): Map<String, String?> = keySet().associateWith { getString(it) }
