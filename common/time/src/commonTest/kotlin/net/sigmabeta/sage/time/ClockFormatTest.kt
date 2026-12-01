package net.sigmabeta.sage.time

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Duration
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

class ClockFormatTest {
    @Test
    fun clockStyleTableWithHoursWhenNeeded() {
        val cases = listOf(
            Duration.ZERO to "0:00",
            999.milliseconds to "0:00",
            1.seconds to "0:01",
            59.seconds to "0:59",
            60.seconds to "1:00",
            61.seconds to "1:01",
            (59.minutes + 59.seconds) to "59:59",
            1.hours to "1:00:00",
            (1.hours + 1.seconds) to "1:00:01",
            (10.hours + 5.minutes + 9.seconds) to "10:05:09",
            (-1).seconds to "0:00",
            (-61).seconds to "0:00",
            (-1).hours to "0:00",
        )

        cases.forEach { (duration, expected) ->
            assertEquals(expected, formatClock(duration), "formatClock($duration)")
        }
    }

    @Test
    fun clockStyleTableWithMinutesOnly() {
        val cases = listOf(
            Duration.ZERO to "0:00",
            59.seconds to "0:59",
            60.seconds to "1:00",
            (59.minutes + 59.seconds) to "59:59",
            1.hours to "60:00",
            (1.hours + 1.minutes + 1.seconds) to "61:01",
            (-1).seconds to "0:00",
        )

        cases.forEach { (duration, expected) ->
            assertEquals(expected, formatClock(duration, ClockHours.Never), "formatClock($duration, Never)")
        }
    }

    @Test
    fun negativeDurationsClampInsteadOfPrintingASignedRemainder() {
        // A plain "%d:%02d" over a negative millisecond count gives "0:-1"; the shared form clamps.
        assertEquals("0:00", formatClock((-1_000).milliseconds))
        assertEquals("0:00", formatClock((-61_000).milliseconds, ClockHours.Never))
    }

    @Test
    fun unknownDurationsShowTheCallersPlaceholder() {
        assertEquals("—", formatClockOrPlaceholder(null, "—"))
        assertEquals("—", formatClockOrPlaceholder((-1).seconds, "—"))
        assertEquals("0:00", formatClockOrPlaceholder(Duration.ZERO, "—"))
        assertEquals("59:59", formatClockOrPlaceholder(59.minutes + 59.seconds, "—"))
        assertEquals("1:00:00", formatClockOrPlaceholder(1.hours, "—"))
        assertEquals("60:00", formatClockOrPlaceholder(1.hours, "?", ClockHours.Never))
    }
}
