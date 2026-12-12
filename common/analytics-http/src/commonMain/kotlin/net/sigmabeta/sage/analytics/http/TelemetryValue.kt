package net.sigmabeta.sage.analytics.http

/** A typed attribute value. Each case maps onto one OTLP `AnyValue` kind. */
sealed interface TelemetryValue {
    /** Encoded as `stringValue`. */
    data class Text(val value: String) : TelemetryValue

    /** Encoded as `intValue` (a decimal string, as OTLP JSON requires for 64-bit integers). */
    data class Integer(val value: Long) : TelemetryValue

    /** Encoded as `doubleValue`; a NaN or infinite value is sent as its `stringValue` instead. */
    data class Decimal(val value: Double) : TelemetryValue

    /** Encoded as `boolValue`. */
    data class Flag(val value: Boolean) : TelemetryValue
}
