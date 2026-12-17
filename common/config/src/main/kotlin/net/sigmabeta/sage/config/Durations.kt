package net.sigmabeta.sage.config

import java.time.Duration
import java.util.regex.Pattern

// Microseconds may be spelled with the micro sign (U+00B5) or the Greek small mu (U+03BC).
private val DURATION_PART = Pattern.compile("""(\d+(?:\.\d+)?)(ns|us|µs|μs|ms|s|m|h)""")

private const val NANOS_PER_MICRO = 1e3
private const val NANOS_PER_MILLI = 1e6
private const val NANOS_PER_SECOND = 1e9
private const val NANOS_PER_MINUTE = 60 * NANOS_PER_SECOND
private const val NANOS_PER_HOUR = 60 * NANOS_PER_MINUTE

private val UNIT_NANOS: Map<String, Double> = mapOf(
    "ns" to 1.0,
    "us" to NANOS_PER_MICRO,
    "µs" to NANOS_PER_MICRO,
    "μs" to NANOS_PER_MICRO,
    "ms" to NANOS_PER_MILLI,
    "s" to NANOS_PER_SECOND,
    "m" to NANOS_PER_MINUTE,
    "h" to NANOS_PER_HOUR,
)

/**
 * Parses a Go-style duration (`30s`, `1m30s`, `500ms`, `1.5h`, optionally signed) into a [Duration], or
 * returns null when the text is not one. Every number needs a unit: a bare number, `0` included, is refused
 * rather than given a unit silently.
 */
fun parseDuration(text: String): Duration? {
    val trimmed = text.trim()
    val start = if (trimmed.startsWith("-") || trimmed.startsWith("+")) 1 else 0
    val sign = if (trimmed.startsWith("-")) -1.0 else 1.0
    var index = start
    var nanos = 0.0
    var valid = trimmed.length > start
    while (valid && index < trimmed.length) {
        val matcher = DURATION_PART.matcher(trimmed).region(index, trimmed.length)
        valid = matcher.lookingAt()
        if (valid) {
            nanos += matcher.group(1).orEmpty().toDouble() * UNIT_NANOS.getValue(matcher.group(2).orEmpty())
            index = matcher.end()
        }
    }
    return if (valid) Duration.ofNanos((sign * nanos).toLong()) else null
}

private val CLOCK = Pattern.compile("^(\\d{2}):(\\d{2})$")
private const val LAST_HOUR = 23
private const val LAST_MINUTE = 59
private const val MINUTES_PER_HOUR = 60L

/**
 * Parses a local `HH:MM` time of day (`00:00` to `23:59`, two digits each) into the time since local midnight,
 * or returns null when it is not one.
 */
fun parseClock(text: String): Duration? {
    val matcher = CLOCK.matcher(text.trim())
    if (!matcher.matches()) return null
    val hour = matcher.group(1).orEmpty().toInt()
    val minute = matcher.group(2).orEmpty().toInt()
    return if (hour > LAST_HOUR || minute > LAST_MINUTE) null else Duration.ofMinutes(hour * MINUTES_PER_HOUR + minute)
}
