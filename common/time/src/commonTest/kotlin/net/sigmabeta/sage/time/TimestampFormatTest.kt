package net.sigmabeta.sage.time

import kotlinx.datetime.TimeZone
import kotlinx.datetime.UtcOffset
import kotlinx.datetime.asTimeZone
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.time.Instant

/** UTC and fixed offsets only, so it runs on every target. */
class TimestampFormatTest {
    private val yearEnd = Instant.parse("2025-12-31T23:59:59Z")
    private val plusNine = UtcOffset(hours = 9).asTimeZone()

    @Test
    fun everyLayoutFollowsTheZone() {
        assertEquals("2025-12-31 23:59:59", formatTimestamp(yearEnd, TimeZone.UTC, TimestampFormats.DateTimeSeconds))
        assertEquals("2026-01-01 08:59:59", formatTimestamp(yearEnd, plusNine, TimestampFormats.DateTimeSeconds))
        assertEquals("08:59:59", formatTimestamp(yearEnd, plusNine, TimestampFormats.TimeSeconds))
        assertEquals("2026-01-01", formatTimestamp(yearEnd, plusNine, TimestampFormats.IsoDate))
    }

    @Test
    fun buildDateIsIsoOrNull() {
        assertEquals("1970-01-01", formatBuildDate(0L, TimeZone.UTC))
        assertEquals("2026-01-01", formatBuildDate(yearEnd.toEpochMilliseconds(), plusNine))
        assertNull(formatBuildDate(null, TimeZone.UTC))
    }
}
