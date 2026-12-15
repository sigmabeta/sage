package net.sigmabeta.sage.time

import kotlinx.datetime.LocalDate
import java.time.ZoneId
import java.util.Locale
import java.util.TimeZone
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.time.Clock
import kotlin.time.Instant

class JavaTimeProviderTest {
    private val yearEnd = Instant.parse("2025-12-31T23:59:59Z")

    private class FixedClock(private val instant: Instant) : Clock {
        override fun now(): Instant = instant
    }

    private fun provider(
        now: Instant = yearEnd,
        zone: ZoneId = ZoneId.of("UTC"),
        locale: Locale = Locale.GERMANY,
    ) = JavaTimeProvider(FixedClock(now), zone, locale)

    @Test
    fun nowComesFromTheInjectedClock() {
        assertEquals(yearEnd, provider().now())
    }

    @Test
    fun localDatesParseOrAreNull() {
        val provider = provider()
        assertEquals(LocalDate(2025, 12, 31), provider.localDateFromString("2025-12-31"))
        assertNull(provider.localDateFromString("31/12/2025"))
        assertNull(provider.localDateFromString(""))
    }

    @Test
    fun longDateUsesTheGivenZoneAndLocale() {
        assertEquals("31. Dezember 2025", provider().longDateTextFromMillis(yearEnd.toEpochMilliseconds()))
        assertEquals(
            "1. Januar 2026",
            provider(zone = ZoneId.of("Asia/Tokyo")).longDateTextFromMillis(yearEnd.toEpochMilliseconds()),
        )
    }

    @Test
    fun longDateOfZeroMeansNowOnTheInjectedClock() {
        assertEquals("31. Dezember 2025", provider().longDateTextFromMillis(0L))
        assertEquals("1. Januar 2026", provider(now = Instant.parse("2026-01-01T00:00:00Z")).longDateTextFromMillis(0L))
    }

    @Test
    fun longDateTimeIsMediumStyleInTheGivenZone() {
        assertEquals("31.12.2025, 23:59:59", provider().longDateTimeText(yearEnd))
        assertEquals(
            "01.01.2026, 08:59:59",
            provider(zone = ZoneId.of("Asia/Tokyo")).longDateTimeText(yearEnd),
        )
    }

    @Test
    fun longDateTimeAcrossDaylightSavingTransitions() {
        val berlin = ZoneId.of("Europe/Berlin")
        assertEquals(
            "30.03.2025, 01:59:59",
            provider(zone = berlin).longDateTimeText(Instant.parse("2025-03-30T00:59:59Z")),
        )
        assertEquals(
            "30.03.2025, 03:00:00",
            provider(zone = berlin).longDateTimeText(Instant.parse("2025-03-30T01:00:00Z")),
        )
    }

    @Test
    fun defaultsFollowTheSystemZoneAndLocaleAfterConstruction() {
        val previousLocale = Locale.getDefault()
        val previousTimeZone = TimeZone.getDefault()
        try {
            val provider = JavaTimeProvider(FixedClock(yearEnd))

            Locale.setDefault(Locale.US)
            TimeZone.setDefault(TimeZone.getTimeZone("UTC"))
            assertEquals("December 31, 2025", provider.longDateTextFromMillis(yearEnd.toEpochMilliseconds()))
            assertEquals(
                JavaTimeProvider(FixedClock(yearEnd), ZoneId.of("UTC"), Locale.US).longDateTimeText(yearEnd),
                provider.longDateTimeText(yearEnd),
            )

            Locale.setDefault(Locale.GERMANY)
            TimeZone.setDefault(TimeZone.getTimeZone("Asia/Tokyo"))
            assertEquals("1. Januar 2026", provider.longDateTextFromMillis(yearEnd.toEpochMilliseconds()))
            assertEquals(
                JavaTimeProvider(FixedClock(yearEnd), ZoneId.of("Asia/Tokyo"), Locale.GERMANY)
                    .longDateTimeText(yearEnd),
                provider.longDateTimeText(yearEnd),
            )
        } finally {
            Locale.setDefault(previousLocale)
            TimeZone.setDefault(previousTimeZone)
        }
    }

    @Test
    fun plainLongDateHasNoZeroSpecialCase() {
        assertEquals("1. Januar 1970", formatLongDate(0L, ZoneId.of("UTC"), Locale.GERMANY))
        assertEquals(
            "31. Dezember 2025",
            formatLongDate(yearEnd.toEpochMilliseconds(), ZoneId.of("UTC"), Locale.GERMANY),
        )
    }
}
