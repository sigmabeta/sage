package net.sigmabeta.sage.perfbench.device

import android.annotation.SuppressLint
import androidx.benchmark.json.BenchmarkData

/** The macrobenchmark's typed result, reduced to the plain [RawMetrics] the extraction code reads. */
@SuppressLint("RestrictedApi")
internal fun BenchmarkData.TestResult.toRawMetrics(): RawMetrics = RawMetrics(
    single = metrics.mapValues { it.value.runs },
    sampled = sampledMetrics.mapValues { it.value.runs },
)
