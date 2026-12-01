package net.sigmabeta.sage.perfbench.device

import net.sigmabeta.sage.perfbench.StartupMeasurement
import net.sigmabeta.sage.perfbench.TraceSectionMeasurement
import net.sigmabeta.sage.perfbench.UiMeasurement
import net.sigmabeta.sage.perfbench.percentile

/** The macrobenchmark's frame-time metric names, as they appear in its result. */
const val FRAME_DURATION_METRIC = "frameDurationCpuMs"
const val FRAME_OVERRUN_METRIC = "frameOverrunMs"

/** The startup metric an app reports itself fully drawn through. */
const val FULL_DISPLAY_METRIC = "timeToFullDisplayMs"

private const val MEDIAN = 50

/**
 * What a macrobenchmark run measured, stripped of the library's types so extraction is host-testable.
 * [single] holds one value per iteration for single-value metrics (startup, trace sums); [sampled]
 * holds one list of samples per iteration for multi-sample metrics (frame timing).
 */
data class RawMetrics(
    val single: Map<String, List<Double>> = emptyMap(),
    val sampled: Map<String, List<List<Double>>> = emptyMap(),
)

private fun List<Double>.median(): Double = percentile(sorted(), MEDIAN)

/**
 * A scenario's [UiMeasurement]. Frame metrics are pooled across iterations so percentiles and jank
 * come from every measured frame. A trace section the run recorded nothing for is left out, since
 * a section is recorded only when its composable enters composition.
 */
fun uiMeasurement(scenario: String, traceSections: List<String>, metrics: RawMetrics): UiMeasurement =
    UiMeasurement(
        scenario = scenario,
        frameCpuMillis = metrics.sampled[FRAME_DURATION_METRIC]?.flatten().orEmpty(),
        frameOverrunMillis = metrics.sampled[FRAME_OVERRUN_METRIC]?.flatten().orEmpty(),
        traceSections = traceSections.mapNotNull { name ->
            val sum = metrics.single["${name}SumMs"]?.takeIf { it.isNotEmpty() }?.median()
                ?: return@mapNotNull null
            val count = metrics.single["${name}Count"]?.takeIf { it.isNotEmpty() }?.median()
            TraceSectionMeasurement(name = name, sumMs = sum, count = count?.toInt() ?: 0)
        },
    )

/**
 * A scenario's [StartupMeasurement] from the launch samples under [metric]. Fails when there are
 * none: that metric exists only if the app reported itself fully drawn.
 */
fun startupMeasurement(
    scenario: String,
    metrics: RawMetrics,
    metric: String = FULL_DISPLAY_METRIC,
): StartupMeasurement {
    val samples = metrics.single[metric].orEmpty()
    check(samples.isNotEmpty()) {
        "No $metric samples: the benchmarked build must call reportFullyDrawn() once its first content shows."
    }
    return StartupMeasurement(scenario = scenario, timeToFirstContentMillis = samples)
}
