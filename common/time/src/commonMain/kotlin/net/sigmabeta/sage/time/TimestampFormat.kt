package net.sigmabeta.sage.time

import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.LocalTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.format.DateTimeFormat
import kotlinx.datetime.format.char
import kotlinx.datetime.toLocalDateTime
import kotlin.time.Instant

/** Locale-independent timestamp layouts for [formatTimestamp]. */
object TimestampFormats {
    /** `2025-12-31 23:59:59` */
    val DateTimeSeconds: DateTimeFormat<LocalDateTime> = LocalDateTime.Format {
        date(LocalDate.Formats.ISO)
        char(' ')
        time(TIME_SECONDS)
    }

    /** `23:59:59` */
    val TimeSeconds: DateTimeFormat<LocalDateTime> = LocalDateTime.Format {
        time(TIME_SECONDS)
    }

    /** `2025-12-31` */
    val IsoDate: DateTimeFormat<LocalDateTime> = LocalDateTime.Format {
        date(LocalDate.Formats.ISO)
    }
}

/** Formats [instant] as local time in [zone]. The zone and layout are parameters; nothing is read from the system. */
fun formatTimestamp(
    instant: Instant,
    zone: TimeZone,
    format: DateTimeFormat<LocalDateTime>,
): String = format.format(instant.toLocalDateTime(zone))

/** [formatTimestamp] for epoch milliseconds. Zero is a real instant (1970), not "unknown". */
fun formatTimestamp(
    epochMs: Long,
    zone: TimeZone,
    format: DateTimeFormat<LocalDateTime>,
): String = formatTimestamp(Instant.fromEpochMilliseconds(epochMs), zone, format)

/** The ISO local date (for example `2025-05-17`) of a build time in [zone], or `null` when it is unknown. */
fun formatBuildDate(epochMs: Long?, zone: TimeZone): String? =
    epochMs?.let { formatTimestamp(it, zone, TimestampFormats.IsoDate) }

private val TIME_SECONDS = LocalTime.Format {
    hour()
    char(':')
    minute()
    char(':')
    second()
}
