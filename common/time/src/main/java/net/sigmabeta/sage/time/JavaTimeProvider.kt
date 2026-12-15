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
 * parameters, so tests and benchmarks can pin them; omitted zone and locale follow the current
 * system defaults on every call, so a locale or time-zone change is reflected without rebuilding
 * the provider.
 */
class JavaTimeProvider(
    private val clock: Clock = Clock.System,
    private val zone: ZoneId? = null,
    private val locale: Locale? = null,
) : TimeProvider {
    override fun now(): Instant = clock.now()

    override fun localDateFromString(date: String): LocalDate? = runCatching { LocalDate.parse(date) }.getOrNull()

    /** A [timestamp] of zero means "now" on the injected clock. */
    override fun longDateTextFromMillis(timestamp: Long): String? {
        val ms = if (timestamp == 0L) clock.now().toEpochMilliseconds() else timestamp
        return formatLongDate(ms, zone ?: ZoneId.systemDefault(), locale ?: Locale.getDefault())
    }

    override fun longDateTimeText(instant: Instant): String =
        DateTimeFormatter
            .ofLocalizedDateTime(FormatStyle.MEDIUM)
            .withLocale(locale ?: Locale.getDefault())
            .withZone(zone ?: ZoneId.systemDefault())
            .format(java.time.Instant.ofEpochMilli(instant.toEpochMilliseconds()))
}

/** The locale's long date (for example `December 31, 2025`) for [epochMs] in [zone]. Zero is 1970, not "now". */
fun formatLongDate(epochMs: Long, zone: ZoneId, locale: Locale): String =
    DateTimeFormatter
        .ofLocalizedDate(FormatStyle.LONG)
        .withLocale(locale)
        .withZone(zone)
        .format(java.time.Instant.ofEpochMilli(epochMs))
