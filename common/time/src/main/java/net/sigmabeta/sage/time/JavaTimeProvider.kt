package net.sigmabeta.sage.time

import kotlinx.datetime.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale
import kotlin.time.Clock
import kotlin.time.Instant

/**
 * [TimeProvider] backed by `java.time` (API 26+ on Android). The clock, zone and locale are
 * parameters, so tests and benchmarks can pin them; the defaults follow the device.
 */
class JavaTimeProvider(
    private val clock: Clock = Clock.System,
    private val zone: ZoneId = ZoneId.systemDefault(),
    private val locale: Locale = Locale.getDefault(),
) : TimeProvider {
    private val mediumDateTime: DateTimeFormatter = DateTimeFormatter
        .ofLocalizedDateTime(FormatStyle.MEDIUM)
        .withLocale(locale)
        .withZone(zone)

    override fun now(): Instant = clock.now()

    override fun localDateFromString(date: String): LocalDate? = runCatching { LocalDate.parse(date) }.getOrNull()

    /** A [timestamp] of zero means "now" on the injected clock. */
    override fun longDateTextFromMillis(timestamp: Long): String? {
        val ms = if (timestamp == 0L) clock.now().toEpochMilliseconds() else timestamp
        return formatLongDate(ms, zone, locale)
    }

    override fun longDateTimeText(instant: Instant): String =
        mediumDateTime.format(java.time.Instant.ofEpochMilli(instant.toEpochMilliseconds()))
}

/** The locale's long date (for example `December 31, 2025`) for [epochMs] in [zone]. Zero is 1970, not "now". */
fun formatLongDate(epochMs: Long, zone: ZoneId, locale: Locale): String =
    DateTimeFormatter
        .ofLocalizedDate(FormatStyle.LONG)
        .withLocale(locale)
        .withZone(zone)
        .format(java.time.Instant.ofEpochMilli(epochMs))
