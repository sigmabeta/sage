package net.sigmabeta.sage.time

import kotlinx.datetime.TimeZone
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.time.Instant

/** Named zones live here: kotlinx-datetime on JS has none without an extra npm time-zone database. */
class TimestampFormatZoneTest {
    private val utc = TimeZone.UTC
    private val berlin = TimeZone.of("Europe/Berlin")
    private val tokyo = TimeZone.of("Asia/Tokyo")
    private val losAngeles = TimeZone.of("America/Los_Angeles")

    private val yearEnd = Instant.parse("2025-12-31T23:59:59Z")
    private val yearStart = Instant.parse("2026-01-01T00:00:00Z")

    @Test
    fun dateTimeWithSecondsAcrossAYearBoundary() {
        val cases = listOf(
            Triple(yearEnd, utc, "2025-12-31 23:59:59"),
            Triple(yearStart, utc, "2026-01-01 00:00:00"),
            Triple(yearEnd, tokyo, "2026-01-01 08:59:59"),
            Triple(yearStart, losAngeles, "2025-12-31 16:00:00"),
        )
        cases.forEach { (instant, zone, expected) ->
            assertEquals(
                expected,
                formatTimestamp(instant, zone, TimestampFormats.DateTimeSeconds),
                "$instant in $zone",
            )
        }
    }

    @Test
    fun timeOfDayAcrossASpringForwardGap() {
        // Berlin skips 02:00-03:00 on 2025-03-30: 00:59:59Z is 01:59:59 CET, 01:00:00Z is 03:00:00 CEST.
        assertEquals(
            "01:59:59",
            formatTimestamp(Instant.parse("2025-03-30T00:59:59Z"), berlin, TimestampFormats.TimeSeconds),
        )
        assertEquals(
            "03:00:00",
            formatTimestamp(Instant.parse("2025-03-30T01:00:00Z"), berlin, TimestampFormats.TimeSeconds),
        )
    }

    @Test
    fun timeOfDayAcrossAFallBackRepeat() {
        // Berlin repeats 02:00-03:00 on 2025-10-26: both 00:30Z and 01:30Z print as 02:30:00.
        assertEquals(
            "02:30:00",
            formatTimestamp(Instant.parse("2025-10-26T00:30:00Z"), berlin, TimestampFormats.TimeSeconds),
        )
        assertEquals(
            "02:30:00",
            formatTimestamp(Instant.parse("2025-10-26T01:30:00Z"), berlin, TimestampFormats.TimeSeconds),
        )
    }

    @Test
    fun epochMillisOverloadMatchesTheInstantOverload() {
        assertEquals(
            "2025-12-31 23:59:59",
            formatTimestamp(yearEnd.toEpochMilliseconds(), utc, TimestampFormats.DateTimeSeconds),
        )
        // Epoch zero is a real instant, not "unknown": it formats as 1970.
        assertEquals("1970-01-01 00:00:00", formatTimestamp(0L, utc, TimestampFormats.DateTimeSeconds))
    }

    @Test
    fun milliPrecisionIsTruncatedNotRounded() {
        assertEquals(
            "2025-12-31 23:59:59",
            formatTimestamp(yearEnd.toEpochMilliseconds() + 999, utc, TimestampFormats.DateTimeSeconds),
        )
    }

    @Test
    fun buildDateIsTheIsoLocalDateInTheGivenZone() {
        assertEquals("2025-12-31", formatBuildDate(yearEnd.toEpochMilliseconds(), utc))
        assertEquals("2026-01-01", formatBuildDate(yearEnd.toEpochMilliseconds(), tokyo))
        assertEquals("2025-12-31", formatBuildDate(yearStart.toEpochMilliseconds(), losAngeles))
        assertEquals("1970-01-01", formatBuildDate(0L, utc))
    }

    @Test
    fun unknownBuildDateStaysNull() {
        assertNull(formatBuildDate(null, utc))
    }
}
