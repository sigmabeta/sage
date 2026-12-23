package net.sigmabeta.sage.telemetry

import net.sigmabeta.sage.testing.FakeTelemetry
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class TelemetryAndroidHatchetTest {
    private val telemetry = FakeTelemetry()
    private val forwarder = TelemetryErrorForwarder().apply { attach(telemetry) }
    private val hatchet = TelemetryAndroidHatchet(enabled = false, fallbackTag = "Sample", forwarder = forwarder)

    @Test
    fun `an error keeps the calling class as its tag and becomes an error Event under it`() {
        hatchet.e("Failed to read /home/alice/notes.txt")

        assertEquals("TelemetryAndroidHatchetTest", hatchet.recentErrors.single().tag)
        assertEquals(
            listOf<FakeTelemetry.Call>(FakeTelemetry.Call.Error("TelemetryAndroidHatchetTest")),
            telemetry.calls,
        )
    }

    @Test
    fun `below error level nothing is sent`() {
        hatchet.w("Slow read")

        assertTrue(telemetry.calls.isEmpty())
    }

    @Test
    fun `the unforwarded view keeps the tag and the error ring but sends nothing`() {
        hatchet.withoutTelemetry().e("Telemetry send failed: 503")

        assertEquals("TelemetryAndroidHatchetTest", hatchet.recentErrors.single().tag)
        assertTrue(telemetry.calls.isEmpty())
    }

    @Test
    fun `an error with no caller frame is sent under the app's fallback tag`() {
        TelemetryAndroidHatchet(false, "Sample", forwarder, stackOf = { emptyArray() }).e("Lost")

        assertEquals(listOf<FakeTelemetry.Call>(FakeTelemetry.Call.Error("Sample")), telemetry.calls)
    }
}
