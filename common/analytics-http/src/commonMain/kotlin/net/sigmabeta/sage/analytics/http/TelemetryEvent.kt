package net.sigmabeta.sage.analytics.http

import kotlin.time.Instant

/**
 * One telemetry record before encoding: an event [name], a [severity], typed [attributes] and an
 * optional [timestamp]. A null [timestamp] means "now": the sink stamps it when it records the event.
 *
 * Attribute values must already be safe to send. Pass free text through [redact] first.
 */
data class TelemetryEvent(
    val name: String,
    val severity: TelemetrySeverity = TelemetrySeverity.INFO,
    val attributes: Map<String, TelemetryValue> = emptyMap(),
    val timestamp: Instant? = null,
)
