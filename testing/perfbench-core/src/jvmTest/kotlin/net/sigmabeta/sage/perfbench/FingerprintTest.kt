package net.sigmabeta.sage.perfbench

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class FingerprintTest {
    @Test
    fun `builds a device fingerprint from probed facts`() {
        val fingerprint = deviceFingerprint(
            DeviceEnvironment(
                manufacturer = "Google",
                model = "Pixel 8",
                androidBuild = "AP1A.240505.004",
                abi = "arm64-v8a",
                thermalStatus = "none",
                appVersion = "0.1.0",
            ),
        )

        assertEquals("Google", fingerprint.manufacturer)
        assertEquals("Pixel 8", fingerprint.model)
        assertEquals("AP1A.240505.004", fingerprint.androidBuild)
        assertEquals("arm64-v8a", fingerprint.abi)
        assertEquals("none", fingerprint.thermalStatus)
        assertEquals("0.1.0", fingerprint.appVersion)
    }

    @Test
    fun `a baseline is keyed by model and abi with unsafe characters replaced`() {
        fun key(model: String, abi: String) = DeviceFingerprint("x", model, "b", abi, "none", "1").baselineKey()

        assertEquals("Pixel_7-arm64-v8a", key("Pixel 7", "arm64-v8a"))
        assertEquals("Pixel_3_XL-arm64-v8a", key("Pixel 3 XL", "arm64-v8a"))
        assertEquals("GM1917-arm64-v8a", key("GM1917", "arm64-v8a"))
        assertEquals("a_b_c-x86_64", key("a/b c", "x86_64"))
    }

    @Test
    fun `two abis of one model do not share a baseline`() {
        fun key(abi: String) = DeviceFingerprint("x", "Pixel 8", "b", abi, "none", "1").baselineKey()

        assertNotEquals(key("arm64-v8a"), key("armeabi-v7a"))
    }
}
