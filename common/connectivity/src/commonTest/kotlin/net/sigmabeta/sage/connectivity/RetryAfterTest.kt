package net.sigmabeta.sage.connectivity

import kotlin.test.Test
import kotlin.test.assertEquals

class RetryAfterTest {
    @Test
    fun `reads whole seconds as milliseconds`() {
        assertEquals(5_000L, parseRetryAfterMs("5"))
        assertEquals(0L, parseRetryAfterMs("0"))
        assertEquals(120_000L, parseRetryAfterMs("120"))
    }

    @Test
    fun `trims surrounding whitespace`() {
        assertEquals(5_000L, parseRetryAfterMs(" 5 "))
        assertEquals(5_000L, parseRetryAfterMs("\t5\n"))
    }

    @Test
    fun `has no delay without a value`() {
        assertEquals(null, parseRetryAfterMs(null))
        assertEquals(null, parseRetryAfterMs(""))
        assertEquals(null, parseRetryAfterMs("   "))
    }

    @Test
    fun `rejects a negative delay`() {
        assertEquals(null, parseRetryAfterMs("-1"))
    }

    @Test
    fun `rejects a non-numeric value`() {
        assertEquals(null, parseRetryAfterMs("five"))
        assertEquals(null, parseRetryAfterMs("5s"))
        assertEquals(null, parseRetryAfterMs("1.5"))
    }

    @Test
    fun `rejects an HTTP-date`() {
        assertEquals(null, parseRetryAfterMs("Wed, 21 Oct 2015 07:28:00 GMT"))
    }

    @Test
    fun `rejects seconds beyond the millisecond range`() {
        assertEquals(null, parseRetryAfterMs("9223372036854775807"))
    }

    @Test
    fun `accepts the largest convertible second count`() {
        assertEquals(9_223_372_036_854_775_000L, parseRetryAfterMs("9223372036854775"))
    }
}
