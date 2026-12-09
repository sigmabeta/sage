package net.sigmabeta.sage.connectivity

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class HttpExceptionTest {
    @Test
    fun `carries the status code and message`() {
        val error = HttpException(503, "Service Unavailable")

        assertEquals(503, error.code)
        assertEquals("Service Unavailable", error.message)
    }

    @Test
    fun `has no retry hint unless one is passed`() {
        assertEquals(null, HttpException(503, "Service Unavailable").retryAfterMs)
    }

    @Test
    fun `carries the retry hint`() {
        val error = HttpException(429, "Too Many Requests", retryAfterMs = 30_000L)

        assertEquals(30_000L, error.retryAfterMs)
    }

    @Test
    fun `can be thrown and caught from common code`() {
        val caught = assertFailsWith<HttpException> { throw HttpException(404, "no such page") }

        assertEquals(404, caught.code)
    }

    @Test
    fun `is an ordinary exception`() {
        val error: Throwable = HttpException(500, "boom")

        assertEquals("boom", error.message)
    }
}
