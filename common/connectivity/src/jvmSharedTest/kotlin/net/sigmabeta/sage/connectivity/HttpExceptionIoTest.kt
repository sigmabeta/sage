package net.sigmabeta.sage.connectivity

import java.io.IOException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

class HttpExceptionIoTest {
    @Test
    fun `is an IOException on the JVM family`() {
        val error: Throwable = HttpException(502, "bad gateway")

        assertIs<IOException>(error)
        assertEquals("bad gateway", error.message)
    }

    @Test
    fun `has the name callers already match on`() {
        assertEquals("net.sigmabeta.sage.connectivity.HttpException", HttpException::class.java.name)
    }
}
