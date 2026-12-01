package net.sigmabeta.sage.perfbench.device

import kotlinx.serialization.json.JsonObject
import net.sigmabeta.sage.perfbench.Axis
import net.sigmabeta.sage.perfbench.DeviceFingerprint
import net.sigmabeta.sage.perfbench.PerfConfig
import net.sigmabeta.sage.perfbench.PerfResult
import net.sigmabeta.sage.perfbench.STARTUP_CLASS
import net.sigmabeta.sage.perfbench.StartupAxis
import net.sigmabeta.sage.perfbench.StartupAxisConfig
import net.sigmabeta.sage.perfbench.StartupResult
import net.sigmabeta.sage.perfbench.UI_CLASS
import net.sigmabeta.sage.perfbench.UiAxis
import net.sigmabeta.sage.perfbench.UiAxisConfig
import net.sigmabeta.sage.perfbench.UiResult

/**
 * Collects the Scenarios of one axis into a single `results-<axis>.json` document. Re-adding a
 * Scenario id replaces its earlier result. The document must only be written once every selected
 * Scenario has completed (see [AxisOutcome.completedOrThrow]).
 */
class AxisAccumulator<R>(
    val axis: String,
    private val idOf: (R) -> String,
    private val toAxis: (List<R>) -> Axis,
) {
    private val finished = LinkedHashMap<String, R>()

    /** The ids finished so far, in the order they first finished. */
    val scenarioIds: List<String> get() = finished.keys.toList()

    fun add(result: R) {
        finished[idOf(result)] = result
    }

    /** The document for everything added. */
    fun toPerfResult(
        generated: String,
        machine: DeviceFingerprint,
        fixtureHash: String? = null,
        provenance: JsonObject? = null,
    ): PerfResult {
        check(finished.isNotEmpty()) { "No Scenario has finished on axis '$axis'" }
        return PerfResult(
            generated = generated,
            config = PerfConfig(scenarios = scenarioIds),
            machine = machine,
            axes = mapOf(axis to toAxis(finished.values.toList())),
            fixtureHash = fixtureHash,
            provenance = provenance,
        )
    }

    companion object {
        const val UI_AXIS = UI_CLASS
        const val STARTUP_AXIS = STARTUP_CLASS

        fun ui(iterations: Int): AxisAccumulator<UiResult> =
            AxisAccumulator(UI_AXIS, UiResult::scenario) { UiAxis(UiAxisConfig(iterations), it) }

        fun startup(iterations: Int): AxisAccumulator<StartupResult> =
            AxisAccumulator(STARTUP_AXIS, StartupResult::scenario) { StartupAxis(StartupAxisConfig(iterations), it) }
    }
}

/** What a class's Scenarios did: the results of those that completed and the failure of each that did not. */
class AxisOutcome<R>(val results: List<R>, val failures: List<Pair<String, Throwable>>) {
    /**
     * The results, but only if every Scenario completed. Any failure throws, listing each one, so
     * the caller never gets a partial set to write: a document with some Scenarios missing could be
     * recorded as a first Baseline or pass a comparison as merely flagged.
     */
    fun completedOrThrow(): List<R> {
        if (failures.isNotEmpty()) {
            val total = results.size + failures.size
            val summary = failures.joinToString("\n") { (id, failure) -> "  $id: ${failure.message}" }
            throw AssertionError("${failures.size} of $total Scenarios failed:\n$summary", failures.first().second)
        }
        return results
    }
}

/**
 * Runs [run] for every item, even after one fails, so a single run diagnoses every broken Scenario.
 * Whether the results may be written is decided by [AxisOutcome.completedOrThrow].
 */
fun <T, R> runScenarios(items: List<T>, id: (T) -> String, run: (T) -> R): AxisOutcome<R> {
    val results = mutableListOf<R>()
    val failures = mutableListOf<Pair<String, Throwable>>()
    items.forEach { item ->
        try {
            results += run(item)
        } catch (@Suppress("TooGenericExceptionCaught") failure: Throwable) {
            failures += id(item) to failure
        }
    }
    return AxisOutcome(results, failures)
}
