package net.sigmabeta.sage.perfbench.device

/** What a result records when a fact about the device could not be probed. */
internal const val UNKNOWN = "unknown"

/**
 * The label for a platform thermal status. The numbers are `PowerManager.THERMAL_STATUS_*` (0 for
 * none through 6 for shutdown), written out so the mapping is testable on the JVM.
 */
fun thermalStatusName(status: Int): String = THERMAL_NAMES.getOrElse(status) { UNKNOWN }

private val THERMAL_NAMES = listOf("none", "light", "moderate", "severe", "critical", "emergency", "shutdown")
