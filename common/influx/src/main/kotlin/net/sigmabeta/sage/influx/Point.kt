package net.sigmabeta.sage.influx

import java.time.Instant

/**
 * One InfluxDB point: a [measurement], its [tags] (indexed strings; an empty value is left out when encoded), its
 * [fields] (at least one) and the [time] it describes. The maps keep the caller's order, which
 * [LineProtocol.encode] uses with [KeyOrder.AsGiven].
 */
data class Point(
    val measurement: String,
    val tags: Map<String, String>,
    val fields: Map<String, FieldValue>,
    val time: Instant,
) {
    init {
        require(measurement.isNotBlank()) { "a point needs a measurement" }
        require(fields.isNotEmpty()) { "a point needs at least one field" }
    }

    /** [time] in nanoseconds since the epoch, as written with `precision=ns`. */
    val epochNanos: Long get() = time.epochSecond * NANOS_PER_SECOND + time.nano

    companion object {
        private const val NANOS_PER_SECOND = 1_000_000_000L

        /** The instant [nanos] nanoseconds after the epoch, for callers that compute timestamps in nanoseconds. */
        fun instantOfNanos(nanos: Long): Instant = Instant.ofEpochSecond(0, nanos)
    }
}

/** A field's value. */
sealed interface FieldValue {
    /** A whole number, written with the `i` suffix. */
    data class IntegerValue(val value: Long) : FieldValue

    /** A finite floating-point number, written by [LineProtocol.formatFloat]. */
    data class FloatValue(val value: Double) : FieldValue {
        init {
            require(value.isFinite()) { "a float field must be finite" }
        }
    }

    /** `true` or `false`. */
    data class BooleanValue(val value: Boolean) : FieldValue

    /** A string, written double-quoted. */
    data class StringValue(val value: String) : FieldValue
}
