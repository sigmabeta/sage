package net.sigmabeta.sage.telemetry

import kotlin.test.Test
import kotlin.test.assertEquals

class AndroidTelemetryDeviceTest {
    @Test
    fun `facts the platform leaves null are blank`() {
        // On the host every android.os.Build field is null.
        assertEquals(
            TelemetryDevice(TelemetryPlatform.ANDROID, osVersion = "", modelIdentifier = "", abi = ""),
            androidTelemetryDevice(),
        )
    }
}
