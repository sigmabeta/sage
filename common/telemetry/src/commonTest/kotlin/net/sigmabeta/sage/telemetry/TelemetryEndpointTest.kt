package net.sigmabeta.sage.telemetry

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class TelemetryEndpointTest {
    @Test
    fun `the endpoint never prints its token`() {
        assertEquals(
            "TelemetryEndpoint(url=https://collector.example.com/v1/logs, token=***)",
            TelemetryEndpoint(url = "https://collector.example.com/v1/logs", token = "write-token").toString(),
        )
    }

    @Test
    fun `a blank URL is blank whatever the token`() {
        assertTrue(TelemetryEndpoint(url = " ", token = "write-token").isBlank)
    }
}
