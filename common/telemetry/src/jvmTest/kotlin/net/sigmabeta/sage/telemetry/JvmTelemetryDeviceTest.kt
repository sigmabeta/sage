package net.sigmabeta.sage.telemetry

import kotlin.test.Test
import kotlin.test.assertEquals

class JvmTelemetryDeviceTest {
    @Test
    fun `the device names the OS and architecture and leaves the model blank`() {
        val device = jvmTelemetryDevice(TelemetryPlatform.SERVER)

        assertEquals(TelemetryPlatform.SERVER, device.platform)
        assertEquals("${System.getProperty("os.name")} ${System.getProperty("os.version")}", device.osVersion)
        assertEquals("", device.modelIdentifier)
        assertEquals(System.getProperty("os.arch"), device.abi)
    }
}
