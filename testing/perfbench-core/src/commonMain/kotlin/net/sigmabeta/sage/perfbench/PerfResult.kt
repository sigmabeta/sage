package net.sigmabeta.sage.perfbench

import kotlinx.serialization.EncodeDefault
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject

/**
 * One perfbench run: the fingerprint-scoped document a device axis writes as `results-<axis>.json`.
 *
 * One file carries every axis measured by a single invocation, keyed by axis name under [axes].
 * Results are never merged across runs — the file is the unit a baseline diff compares against, so
 * the top-level [machine] block applies to all axes in it.
 *
 * There is deliberately no corpus block: an app pins what it measured with [fixtureHash] instead.
 *
 * [fixtureHash] is optional. When either run carries one, two runs are comparable only if both do
 * and the values are equal (see [compareRuns]); an app whose data is deterministic leaves it unset.
 * [provenance] is an app's own free-form record of where the run came from (commits, build flags,
 * corpus facts). SAGE never interprets it: it is read and written back untouched. Both fields are
 * left out of the file when unset, so documents written before they existed keep their exact shape.
 */
@OptIn(ExperimentalSerializationApi::class)
@Serializable
data class PerfResult(
    val generated: String,
    val config: PerfConfig,
    val machine: DeviceFingerprint,
    val axes: Map<String, Axis>,
    @SerialName("fixture_hash") @EncodeDefault(EncodeDefault.Mode.NEVER) val fixtureHash: String? = null,
    @EncodeDefault(EncodeDefault.Mode.NEVER) val provenance: JsonObject? = null,
)

/**
 * The scenarios a run set out to measure — the one fact shared by every axis in a [PerfResult].
 *
 * The per-axis repeat/iteration count lives on each axis's own config, not here: it is the axis
 * that was measured with it, so restating it run-wide would be a second, disagreeable copy.
 */
@Serializable
data class PerfConfig(
    val scenarios: List<String>,
)

/**
 * A named axis of measurement. Each axis keeps its own result shape in the JSON, tagged by a `class`
 * key. [UiAxis] and [StartupAxis] are SAGE's own; any other `class` is an app-defined axis, carried
 * as a [GenericAxis] so it survives a parse and re-serialise untouched (see [AxisSerializer]).
 */
@Serializable(with = AxisSerializer::class)
sealed interface Axis

/**
 * An axis SAGE has no schema for: an app-defined `class` (e.g. an audio axis) and the rest of its
 * JSON object, exactly as read.
 *
 * It can still be compared and baselined if the app declares how, in a `primary_metric` entry of
 * [body]: `{"label": "render wall median (s)", "field": "median", "id_field": "path"}`. Each entry
 * of the axis's `results` array is then keyed by its `id_field` string (default `scenario`) and
 * costed by its numeric `field` (lower is better). An axis without that entry is carried along but
 * takes no part in comparison.
 */
data class GenericAxis(val type: String, val body: JsonObject) : Axis

/** UI rendering/jank — one [UiResult] per scenario (e.g. Home's vertical scroll). */
@Serializable
@SerialName(UI_CLASS)
data class UiAxis(
    val config: UiAxisConfig,
    val results: List<UiResult>,
) : Axis

/** The iteration count a UI axis was measured with. */
@Serializable
data class UiAxisConfig(
    val iterations: Int,
)

/**
 * One UI scenario's measurement.
 *
 * [frameP50Ms]/[frameP90Ms]/[frameP99Ms] are percentiles of the pooled frame CPU durations across
 * iterations — the frame-time distribution a jank investigation reads. [jankPercent] is the share
 * of frames that missed their deadline (a positive `frameOverrunMs`), `null` on devices that can't
 * report frame overrun. [traceSections] carries the labelled trace sums the scenario was told to
 * watch (`GridImage`, `CrossfadeImage`), so a regression in the work *behind* a frame is visible
 * next to the frame-time percentiles.
 */
@Serializable
data class UiResult(
    val scenario: String,
    val frames: Int,
    @SerialName("frame_p50_ms") val frameP50Ms: Double,
    @SerialName("frame_p90_ms") val frameP90Ms: Double,
    @SerialName("frame_p99_ms") val frameP99Ms: Double,
    @SerialName("jank_percent") val jankPercent: Double? = null,
    @SerialName("trace_sections") val traceSections: List<TraceSectionSum> = emptyList(),
)

/** One labelled trace section's pooled work: total time in the section and its instance count. */
@Serializable
data class TraceSectionSum(
    val name: String,
    @SerialName("sum_ms") val sumMs: Double,
    val count: Int,
)

/** App startup — one [StartupResult] per scenario (cold and warm launch). */
@Serializable
@SerialName(STARTUP_CLASS)
data class StartupAxis(
    val config: StartupAxisConfig,
    val results: List<StartupResult>,
) : Axis

/** The launch count a startup axis was measured with. */
@Serializable
data class StartupAxisConfig(
    val iterations: Int,
)

/**
 * One startup scenario's measurement.
 *
 * [timeToFirstContentP50Ms]/[timeToFirstContentP90Ms]/[timeToFirstContentP99Ms] are percentiles of
 * time-to-first-content across the measured launches, where "first content" is the first
 * content-bearing image on Home. [samplesMs] carries each launch's time in measurement order.
 */
@Serializable
data class StartupResult(
    val scenario: String,
    @SerialName("time_to_first_content_p50_ms") val timeToFirstContentP50Ms: Double,
    @SerialName("time_to_first_content_p90_ms") val timeToFirstContentP90Ms: Double,
    @SerialName("time_to_first_content_p99_ms") val timeToFirstContentP99Ms: Double,
    @SerialName("samples_ms") val samplesMs: List<Double>,
)
