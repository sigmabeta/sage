package net.sigmabeta.sage.influx

import java.math.BigDecimal
import kotlin.math.abs

/** The order tags and fields are written in. */
enum class KeyOrder {
    /** Sorted by key, so a point always encodes the same way whatever map built it. */
    Sorted,

    /** The order of the point's maps, for output that must match a fixed layout byte for byte. */
    AsGiven,
}

/**
 * InfluxDB line protocol: `measurement,tag=value field=value timestamp`, one line per [Point], with the timestamp
 * in nanoseconds (write with `precision=ns`). Tags with an empty value are left out. Integers carry the `i` suffix,
 * floats use [formatFloat], strings are double-quoted.
 */
object LineProtocol {
    /** The one line for [point]. */
    fun encode(point: Point, order: KeyOrder = KeyOrder.Sorted): String = buildString {
        append(escapeMeasurement(point.measurement))
        ordered(point.tags, order).forEach { (key, value) ->
            if (value.isNotEmpty()) append(',').append(escapeKey(key)).append('=').append(escapeKey(value))
        }
        append(' ')
        ordered(point.fields, order).entries.forEachIndexed { index, (key, value) ->
            if (index > 0) append(',')
            append(escapeKey(key)).append('=').append(formatValue(value))
        }
        append(' ').append(point.epochNanos)
    }

    /** One line per point, in order. */
    fun lines(points: List<Point>, order: KeyOrder = KeyOrder.Sorted): List<String> = points.map { encode(it, order) }

    /** The body of one write: [lines] joined by newlines. */
    fun body(points: List<Point>, order: KeyOrder = KeyOrder.Sorted): String = lines(points, order).joinToString("\n")

    /** A field value as line protocol writes it. */
    fun formatValue(value: FieldValue): String = when (value) {
        is FieldValue.IntegerValue -> "${value.value}i"
        is FieldValue.FloatValue -> formatFloat(value.value)
        is FieldValue.BooleanValue -> value.value.toString()
        is FieldValue.StringValue -> quoteString(value.value)
    }

    /** Escapes a measurement name: backslash, comma and space. A line break becomes a space. */
    fun escapeMeasurement(text: String): String = escape(text, MEASUREMENT_SPECIALS)

    /**
     * Escapes a tag key, tag value or field key: backslash, comma, equals sign and space. A line break becomes a
     * space.
     */
    fun escapeKey(text: String): String = escape(text, KEY_SPECIALS)

    /** A string field value: double-quoted, with backslash and double quote escaped. */
    fun quoteString(text: String): String = buildString(text.length + 2) {
        append('"')
        text.forEach { c ->
            if (c == '\\' || c == '"') append('\\')
            append(c)
        }
        append('"')
    }

    /**
     * The shortest text that reads back as [value], spelled the way Python's `repr(float)` does (Go's
     * `strconv.FormatFloat` with precision -1 gives the same digits). Decimal exponents from -4 to 15 use fixed
     * notation, always with a decimal point (`0.0001`, `12.0`); outside that range it is scientific notation with a
     * sign and at least two exponent digits (`1e-05`, `1.5e+16`). `nan`, `inf` and `-inf` for the non-finite values.
     */
    fun formatFloat(value: Double): String = when {
        value.isNaN() -> "nan"
        value.isInfinite() -> if (value < 0) "-inf" else "inf"
        value == 0.0 -> if (1.0 / value < 0) "-0.0" else "0.0"
        else -> (if (value < 0) "-" else "") + finiteMagnitude(abs(value))
    }

    private fun finiteMagnitude(value: Double): String {
        val stripped = BigDecimal.valueOf(value).stripTrailingZeros()
        val digits = stripped.unscaledValue().toString()
        val decimalPoint = digits.length - stripped.scale()
        val exponent = decimalPoint - 1
        return when {
            exponent < MIN_FIXED_EXPONENT || exponent > MAX_FIXED_EXPONENT -> {
                val mantissa = if (digits.length == 1) digits else digits[0] + "." + digits.substring(1)
                mantissa + exponentText(exponent)
            }

            decimalPoint <= 0 -> "0." + "0".repeat(-decimalPoint) + digits

            decimalPoint >= digits.length -> digits + "0".repeat(decimalPoint - digits.length) + ".0"

            else -> digits.substring(0, decimalPoint) + "." + digits.substring(decimalPoint)
        }
    }

    /** `e+15`, `e-05`, `e+100`. */
    private fun exponentText(exponent: Int): String {
        val sign = if (exponent >= 0) "+" else "-"
        return "e$sign" + abs(exponent).toString().padStart(2, '0')
    }

    private fun <V> ordered(map: Map<String, V>, order: KeyOrder): Map<String, V> = when (order) {
        KeyOrder.Sorted -> map.toSortedMap()
        KeyOrder.AsGiven -> map
    }

    private fun escape(text: String, specials: String): String = buildString(text.length) {
        text.forEach { c ->
            when (c) {
                '\n', '\r' -> append(' ')
                '\\' -> append("\\\\")
                in specials -> append('\\').append(c)
                else -> append(c)
            }
        }
    }

    private const val MEASUREMENT_SPECIALS = ", "
    private const val KEY_SPECIALS = ",= "
    private const val MIN_FIXED_EXPONENT = -4
    private const val MAX_FIXED_EXPONENT = 15
}
