package net.sigmabeta.sage.telemetry

import kotlin.test.Test
import kotlin.test.assertEquals

class ServerTelemetryEndpointTest {
    private fun read(vararg environment: Pair<String, String>) =
        serverTelemetryEndpoint(mapOf(*environment)::get).let { it.url to it.token }

    @Test
    fun `the values are the environment's, trimmed`() {
        assertEquals(
            "https://c.example.com/v1/logs" to "abc",
            read("SAGE_TELEMETRY_URL" to "https://c.example.com/v1/logs", "SAGE_TELEMETRY_TOKEN" to " abc\n"),
        )
    }

    @Test
    fun `without the variables the endpoint is blank`() {
        assertEquals("" to "", read())
        assertEquals("" to "", read("SAGE_TELEMETRY_URL" to " ", "SAGE_TELEMETRY_TOKEN" to ""))
    }

    @Test
    fun `the build-time variables are not read`() {
        assertEquals(
            "" to "",
            read("SAGE_TELEMETRY_BUILD_URL" to "https://c.example.com/v1/logs", "SAGE_TELEMETRY_BUILD_TOKEN" to "abc"),
        )
    }
}
