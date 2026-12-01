package net.sigmabeta.sage.perfbench

import kotlin.math.exp
import kotlin.math.ln
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull

/** The geometric-mean ratio below which a comparison counts as a regression, unless overridden. */
const val DEFAULT_REGRESSION_THRESHOLD = 0.95

/**
 * One scenario compared between a baseline run and a current run, within its enclosing
 * [AxisComparison].
 *
 * [baselineMetric]/[currentMetric] are that axis's own primary cost metric, and [ratio] is the
 * baseline value divided by the current one. Every primary metric is lower-is-better, so a ratio
 * above one means the current run is better. The two raw values are carried alongside so a report
 * can show the metric the ratio was derived from.
 *
 * [scenario] is axis-specific: a scenario id for both the UI and startup axes. It is the key the
 * axis's two runs are paired by.
 */
@Serializable
data class ScenarioComparison(
    val scenario: String,
    @SerialName("baseline_metric") val baselineMetric: Double,
    @SerialName("current_metric") val currentMetric: Double,
    val ratio: Double,
)

/**
 * Every scenario compared in one axis, plus that axis's summary: the geometric mean of its
 * per-scenario ratios. [metricLabel] names the primary metric the ratios were derived from, so a
 * report can say what its numbers mean without knowing the axis's schema.
 */
@Serializable
data class AxisComparison(
    val axis: String,
    @SerialName("metric_label") val metricLabel: String,
    val scenarios: List<ScenarioComparison>,
    @SerialName("geometric_mean") val geometricMean: Double,
)

/**
 * Every compared axis, plus the overall geometric mean across every compared scenario.
 *
 * [regressed] is the verdict: the overall [geometricMean] fell below [threshold]. The raw ratios
 * stay in the report so a caller can apply a different rule.
 */
@Serializable
data class DiffReport(
    val axes: List<AxisComparison>,
    @SerialName("geometric_mean") val geometricMean: Double,
    val threshold: Double = DEFAULT_REGRESSION_THRESHOLD,
    val regressed: Boolean = geometricMean < threshold,
)

/**
 * Why two runs may not be compared. Each variant names what differed so a report can explain the
 * refusal instead of printing a silently wrong ratio.
 */
sealed interface DiffRefusal {
    val message: String

    /**
     * The runs were measured over different fixtures, or only one of them names its fixture, so the
     * same Scenario may have done different work. `null` means that side carries no fixture hash.
     */
    data class FixtureHashMismatch(val baseline: String?, val current: String?) : DiffRefusal {
        override val message: String =
            "fixture hash differs (baseline ${baseline ?: "has none"}, current ${current ?: "has none"}) — " +
                "the runs were not measured over the same fixture"
    }

    /** The two runs measured a different set of scenarios, so not every scenario has a baseline. */
    data class ScenarioSetMismatch(val baselineOnly: List<String>, val currentOnly: List<String>) : DiffRefusal {
        override val message: String = buildString {
            append("scenario set differs")
            if (baselineOnly.isNotEmpty()) append(" — only baseline: ${baselineOnly.joinToString(", ")}")
            if (currentOnly.isNotEmpty()) append(" — only current: ${currentOnly.joinToString(", ")}")
        }
    }

    /**
     * A scenario's primary metric is zero, negative or not finite (a run that measured nothing), so
     * no ratio over it means anything. [side] is `baseline` or `current`.
     */
    data class UnusableMetric(
        val side: String,
        val axis: String,
        val scenario: String,
        val value: Double,
    ) : DiffRefusal {
        override val message: String =
            "$side metric for $axis scenario $scenario is $value — a cost must be a positive number to compare"
    }

    /** Both runs carry no measurable scenarios, so there is nothing to compare. */
    data object EmptyScenarioSet : DiffRefusal {
        override val message: String = "both runs measured no scenarios — nothing to compare"
    }
}

/** The result of comparing two runs: either a refusal, or the per-axis report. */
sealed interface DiffOutcome {
    data class Refused(val reason: DiffRefusal) : DiffOutcome
    data class Compared(val report: DiffReport) : DiffOutcome
}

/**
 * Compares every axis present in both runs, refusing unless they are comparable.
 *
 * The guards run before any ratio is computed: a different fixture hash (including one side having
 * none) or a different scenario set means no comparison is meaningful, so the caller is handed a
 * [DiffRefusal] rather than a number. When they match, each axis's scenarios are paired by its own
 * key and their ratio computed from that axis's [primaryMetric], plus the geometric mean of each
 * axis's ratios and of every scenario overall.
 */
fun compareRuns(
    baseline: PerfResult,
    current: PerfResult,
    threshold: Double = DEFAULT_REGRESSION_THRESHOLD,
): DiffOutcome {
    require(threshold > 0.0) { "the regression threshold must be positive, was $threshold" }
    comparabilityRefusal(baseline, current)?.let { return DiffOutcome.Refused(it) }
    // Only now: a ratio over an unusable metric is not defined, and the guard above rules those out.
    val axes = baseline.axes.keys.intersect(current.axes.keys).sorted().mapNotNull { axisId ->
        compareAxis(axisId, baseline.axes.getValue(axisId), current.axes.getValue(axisId))
    }
    val ratios = axes.flatMap { it.scenarios }.map { it.ratio }
    return if (ratios.isEmpty()) {
        DiffOutcome.Refused(DiffRefusal.EmptyScenarioSet)
    } else {
        DiffOutcome.Compared(DiffReport(axes, geometricMean(ratios), threshold))
    }
}

/** One axis's per-scenario ratios, or `null` when it has no metric or no scenario measured by both. */
private fun compareAxis(axisId: String, baseline: Axis, current: Axis): AxisComparison? {
    val baselineMetric = baseline.primaryMetric()
    val currentMetric = current.primaryMetric()
    return if (baselineMetric == null || currentMetric == null) {
        null
    } else {
        compareMetrics(axisId, baselineMetric, currentMetric)
    }
}

private fun compareMetrics(axisId: String, baseline: PrimaryMetric, current: PrimaryMetric): AxisComparison? {
    val scenarios = baseline.values.keys.intersect(current.values.keys).sorted().map { key ->
        val baselineValue = baseline.values.getValue(key)
        val currentValue = current.values.getValue(key)
        ScenarioComparison(
            scenario = key,
            baselineMetric = baselineValue,
            currentMetric = currentValue,
            ratio = baselineValue / currentValue,
        )
    }
    return if (scenarios.isEmpty()) {
        null
    } else {
        AxisComparison(
            axis = axisId,
            metricLabel = baseline.label,
            scenarios = scenarios,
            geometricMean = geometricMean(scenarios.map { it.ratio }),
        )
    }
}

/** The first reason the two runs are not comparable, or `null` when every guard passes. */
internal fun comparabilityRefusal(baseline: PerfResult, current: PerfResult): DiffRefusal? {
    val baselineScenarios = baseline.scenarioKeys()
    val currentScenarios = current.scenarioKeys()
    return when {
        baseline.fixtureHash != current.fixtureHash ->
            DiffRefusal.FixtureHashMismatch(baseline.fixtureHash, current.fixtureHash)

        baselineScenarios != currentScenarios -> DiffRefusal.ScenarioSetMismatch(
            baselineOnly = (baselineScenarios - currentScenarios).sorted(),
            currentOnly = (currentScenarios - baselineScenarios).sorted(),
        )

        baselineScenarios.isEmpty() -> DiffRefusal.EmptyScenarioSet

        else -> unusableMetric("baseline", baseline) ?: unusableMetric("current", current)
    }
}

/** The first scenario of [run] whose primary metric cannot be put in a ratio, if any. */
private fun unusableMetric(side: String, run: PerfResult): DiffRefusal? {
    for ((axisId, axis) in run.axes.toSortedMap()) {
        val metric = axis.primaryMetric() ?: continue
        for ((scenario, value) in metric.values.toSortedMap()) {
            if (!value.isFinite() || value <= 0.0) return DiffRefusal.UnusableMetric(side, axisId, scenario, value)
        }
    }
    return null
}

/** Every scenario the run measured, across every axis, as `axis:scenario` keys. */
private fun PerfResult.scenarioKeys(): Set<String> =
    axes.entries.flatMap { (axis, value) ->
        value.resultKeys().map { key -> "$axis:$key" }
    }.toSet()

/** Every result identity an axis carries. */
private fun Axis.resultKeys(): List<String> = when (this) {
    is UiAxis -> results.map { it.scenario }
    is StartupAxis -> results.map { it.scenario }
    is GenericAxis -> entriesById().keys.toList()
}

/** One axis's primary cost metric: what its ratios are computed from, and how to label it. */
internal data class PrimaryMetric(val label: String, val values: Map<String, Double>)

/**
 * The single per-axis metric lookup: the headline cost of each axis's scenarios, lower-is-better.
 *
 * [Axis] is sealed, so a new axis cannot be added without this `when` failing to compile — there is
 * one place, not a cascade, that decides what each axis is measured by.
 */
internal fun Axis.primaryMetric(): PrimaryMetric? = when (this) {
    is UiAxis -> PrimaryMetric(
        label = "frame p50 (ms)",
        values = results.associate { it.scenario to it.frameP50Ms },
    )

    is StartupAxis -> PrimaryMetric(
        label = "time to first content p50 (ms)",
        values = results.associate { it.scenario to it.timeToFirstContentP50Ms },
    )

    is GenericAxis -> genericPrimaryMetric()
}

/**
 * An app-defined axis's primary metric, read from the `primary_metric` entry it declares (see
 * [GenericAxis]). `null` when it declares none, or one that is malformed — such an axis is carried
 * but never compared, rather than compared wrongly. Entries missing the id or a numeric cost are
 * skipped, so an errored entry is recorded in the file without being compared.
 */
private fun GenericAxis.genericPrimaryMetric(): PrimaryMetric? {
    val spec = body["primary_metric"] as? JsonObject
    val label = spec?.get("label").stringOrNull()
    val field = spec?.get("field").stringOrNull()
    val values = resultObjects().mapNotNull { entry ->
        val id = entry[idField()].stringOrNull()
        val cost = entry[field.orEmpty()].numberOrNull()
        if (id == null || cost == null) null else id to cost
    }.toMap()
    return if (label == null || field == null) null else PrimaryMetric(label, values)
}

/** The result entries of a [GenericAxis] keyed by the id its declared `primary_metric` names. */
internal fun GenericAxis.entriesById(): Map<String, JsonObject> =
    resultObjects().mapNotNull { entry -> entry[idField()].stringOrNull()?.let { it to entry } }.toMap()

/** The field a [GenericAxis]'s result entries are keyed by: its declared `id_field`, else `scenario`. */
internal fun GenericAxis.idField(): String =
    (body["primary_metric"] as? JsonObject)?.get("id_field").stringOrNull() ?: "scenario"

private fun GenericAxis.resultObjects(): List<JsonObject> =
    (body["results"] as? JsonArray)?.filterIsInstance<JsonObject>().orEmpty()

private fun JsonElement?.stringOrNull(): String? = (this as? JsonPrimitive)?.takeIf { it.isString }?.content

private fun JsonElement?.numberOrNull(): Double? = (this as? JsonPrimitive)?.takeIf { !it.isString }?.doubleOrNull

/**
 * The geometric mean of [values] — the right summary for ratios, because a 2× improvement and a 2×
 * regression cancel. Computed through logs so a long list of large ratios cannot overflow.
 */
fun geometricMean(values: List<Double>): Double {
    require(values.isNotEmpty()) { "geometric mean of an empty list is undefined" }
    require(values.all { it > 0.0 }) { "geometric mean requires positive values, was $values" }
    return exp(values.sumOf { ln(it) } / values.size)
}
