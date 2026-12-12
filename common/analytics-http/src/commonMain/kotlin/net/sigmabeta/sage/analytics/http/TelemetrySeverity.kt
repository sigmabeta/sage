package net.sigmabeta.sage.analytics.http

/**
 * The severity of a [TelemetryEvent], with its OTLP `severityNumber` (the first number of each OTLP
 * severity range) and `severityText` (the entry's name).
 */
enum class TelemetrySeverity(val otlpNumber: Int) {
    TRACE(otlpNumber = 1),
    DEBUG(otlpNumber = 5),
    INFO(otlpNumber = 9),
    WARN(otlpNumber = 13),
    ERROR(otlpNumber = 17),
    FATAL(otlpNumber = 21),
}
