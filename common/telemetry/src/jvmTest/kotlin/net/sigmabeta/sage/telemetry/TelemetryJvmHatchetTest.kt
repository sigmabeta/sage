package net.sigmabeta.sage.telemetry

import net.sigmabeta.sage.testing.FakeTelemetry
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class TelemetryJvmHatchetTest {
    private val telemetry = FakeTelemetry()
    private val hatchet = TelemetryJvmHatchet(
        fallbackTag = "Sample",
        forwarder = TelemetryErrorForwarder().apply { attach(telemetry) },
        enabled = false,
    )

    @Test
    fun `an error keeps the calling class as its tag and becomes an error Event under it`() {
        hatchet.e("Failed to read /home/alice/notes.txt")

        assertEquals("TelemetryJvmHatchetTest", hatchet.recentErrors.single().tag)
        assertEquals(
            listOf<FakeTelemetry.Call>(FakeTelemetry.Call.Error("TelemetryJvmHatchetTest")),
            telemetry.calls,
        )
    }

    @Test
    fun `below error level nothing is sent`() {
        hatchet.w("Slow read")
        hatchet.i("Started")

        assertTrue(telemetry.calls.isEmpty())
    }

    @Test
    fun `the unforwarded view keeps the tag and the error ring but sends nothing`() {
        hatchet.withoutTelemetry().e("Telemetry send failed: 503")

        assertEquals("TelemetryJvmHatchetTest", hatchet.recentErrors.single().tag)
        assertTrue(telemetry.calls.isEmpty())
    }
}
