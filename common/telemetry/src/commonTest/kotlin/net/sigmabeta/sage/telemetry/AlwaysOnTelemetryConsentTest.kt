package net.sigmabeta.sage.telemetry

import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertTrue

class AlwaysOnTelemetryConsentTest {
    @Test
    fun `a server's consent is on at once and cannot be turned off`() = runTest {
        AlwaysOnTelemetryConsent.setEnabled(false)

        assertTrue(AlwaysOnTelemetryConsent.isEnabled())
        assertTrue(AlwaysOnTelemetryConsent.enabled.first())
    }
}
