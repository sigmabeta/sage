package net.sigmabeta.sage.telemetry

import kotlin.test.Test
import kotlin.test.assertEquals

class BrowserTelemetryDeviceTest {
    @Test
    fun theDeviceIsTheNavigatorsPlatformOrBlankWithoutOne() {
        val platform = js("typeof navigator === 'undefined' ? '' : (navigator.platform || '')").unsafeCast<String>()

        assertEquals(
            TelemetryDevice(TelemetryPlatform.WEB, osVersion = platform, modelIdentifier = "", abi = ""),
            browserTelemetryDevice(),
        )
    }
}
