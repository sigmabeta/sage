package net.sigmabeta.sage.perfbench.device

/** The logcat tag every progress line carries: `adb logcat -s SageBench`. */
const val LOG_TAG = "SageBench"

/** Marks a progress line, so a run's begin/end/section lines are greppable amid an app's own logging. */
const val BENCH_LABEL = "[bench]"

/** The line logged when a device test begins. */
fun beginTestLine(name: String): String = "$BENCH_LABEL begin test=$name"

/** The line logged when a device test ends, with its wall duration. */
fun endTestLine(name: String, ms: Long): String = "$BENCH_LABEL end test=$name ms=$ms"

/**
 * A labelled section's begin line ([ms] null) or end line. Extra [attributes] (such as a scenario
 * id) are appended as `key=value` pairs.
 */
fun sectionLine(phase: String, name: String, attributes: List<Pair<String, String>>, ms: Long?): String =
    buildList {
        add(BENCH_LABEL)
        add(phase)
        add("section=$name")
        attributes.forEach { add("${it.first}=${it.second}") }
        if (ms != null) add("ms=$ms")
    }.joinToString(" ")
