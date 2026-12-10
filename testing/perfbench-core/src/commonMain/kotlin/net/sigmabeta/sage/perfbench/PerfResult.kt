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
 * Results are never merged across runs, so the top-level [machine] block applies to all axes in it.
 *
 * There is deliberately no corpus block: an app pins what it measured with [fixtureHash] instead.
 *
 * [fixtureHash] is optional: it names the data the run measured, so a reader can tell whether two
 * runs did the same work. SAGE carries it and never interprets it; an app whose data is
 * deterministic leaves it unset. [provenance] is an app's own free-form record of where the run
 * came from (commits, build flags, corpus facts). SAGE never interprets it: it is read and written
 * back untouched. Both fields are left out of the file when unset, so documents written before
 * they existed keep their exact shape.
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
 * Whatever the body holds (a `primary_metric` declaration, nested objects, fields added later) is
 * written back exactly as it was read; SAGE reads none of it.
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
 * iterations — the frame-time distribution a jank investigation reads.
 *
 * [slowFramePercent] is the share of those same frames whose CPU time exceeded [frameBudgetMs]
 * (one 60 Hz frame, [FRAME_BUDGET_60HZ_MS]). It is computed on every API, because it needs only the
 * frame durations. It is not jank: the figure is CPU time only — no GPU work, no pipelining — over a
 * fixed budget rather than the display's deadline, so it can count a frame that still met its
 * deadline and miss one that didn't. Compare it over time on one phone; don't read it against
 * [jankPercent]. [frameBudgetMs] is written next to it so the threshold each document used is
 * visible in the data.
 *
 * [jankPercent] is the share of frames that missed their deadline (a positive `frameOverrunMs`). The
 * overrun comes from the platform's frame timeline, which androidx `FrameTimingMetric` reports only
 * on API 31 and up, so it is `null` on older devices.
 *
 * [traceSections] carries the labelled trace sums the scenario was told to watch (`GridImage`,
 * `CrossfadeImage`), so a change in the work *behind* a frame is visible next to the frame-time
 * percentiles.
 */
@OptIn(ExperimentalSerializationApi::class)
@Serializable
data class UiResult(
    val scenario: String,
    val frames: Int,
    @SerialName("frame_p50_ms") val frameP50Ms: Double,
    @SerialName("frame_p90_ms") val frameP90Ms: Double,
    @SerialName("frame_p99_ms") val frameP99Ms: Double,
    @SerialName("jank_percent") val jankPercent: Double? = null,
    @SerialName("slow_frame_percent")
    @EncodeDefault(EncodeDefault.Mode.NEVER)
    val slowFramePercent: Double? = null,
    @SerialName("frame_budget_ms")
    @EncodeDefault(EncodeDefault.Mode.NEVER)
    val frameBudgetMs: Double? = null,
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
