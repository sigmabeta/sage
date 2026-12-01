package net.sigmabeta.sage.time

import kotlin.time.Duration

/** Whether [formatClock] may print an hours field. */
enum class ClockHours {
    /** `m:ss` below one hour, `h:mm:ss` from one hour up. */
    WhenNeeded,

    /** Always `m:ss`; the minutes field grows past 59 (one hour is `60:00`). */
    Never,
}

/**
 * Formats [duration] as a clock: `0:00`, `0:59`, `1:00`, `59:59`, and (with [ClockHours.WhenNeeded])
 * `1:00:00`. Sub-second parts are dropped, not rounded. A negative duration is clamped to `0:00`.
 */
fun formatClock(duration: Duration, hours: ClockHours = ClockHours.WhenNeeded): String {
    val totalSeconds = duration.coerceAtLeast(Duration.ZERO).inWholeSeconds
    val seconds = totalSeconds % SECONDS_PER_MINUTE
    return if (hours == ClockHours.WhenNeeded && totalSeconds >= SECONDS_PER_HOUR) {
        val minutes = (totalSeconds % SECONDS_PER_HOUR) / SECONDS_PER_MINUTE
        "${totalSeconds / SECONDS_PER_HOUR}:${minutes.twoDigits()}:${seconds.twoDigits()}"
    } else {
        "${totalSeconds / SECONDS_PER_MINUTE}:${seconds.twoDigits()}"
    }
}

/**
 * Like [formatClock], but a length that is not known shows [placeholder] instead of a time: `null`
 * and negative durations both count as unknown.
 */
fun formatClockOrPlaceholder(
    duration: Duration?,
    placeholder: String,
    hours: ClockHours = ClockHours.WhenNeeded,
): String = if (duration == null || duration < Duration.ZERO) placeholder else formatClock(duration, hours)

private fun Long.twoDigits(): String = toString().padStart(2, '0')

private const val SECONDS_PER_MINUTE = 60L
private const val SECONDS_PER_HOUR = 3_600L
