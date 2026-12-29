package net.sigmabeta.sage.perfbench

import org.junit.Assert.assertEquals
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
        assertEquals(null, fingerprint.androidRelease)
        assertEquals(null, fingerprint.rom)
    }

    @Test
    fun `carries the Android release and ROM when probed`() {
        val fingerprint = deviceFingerprint(
            DeviceEnvironment(
                manufacturer = "OnePlus",
                model = "GM1917",
                androidBuild = "OnePlus/OnePlus7Pro/OnePlus7Pro:12/SKQ1.211113.001/2203141646:user/release-keys",
                abi = "arm64-v8a",
                thermalStatus = "none",
                appVersion = "0.1.0",
                androidRelease = "17",
                rom = "LineageOS 24.0",
            ),
        )

        assertEquals("17", fingerprint.androidRelease)
        assertEquals("LineageOS 24.0", fingerprint.rom)
    }

    @Test
    fun `names the LineageOS version without build metadata`() {
        assertEquals("LineageOS 24.0", romFromLineageVersion("24.0-20261221-NIGHTLY-guacamole"))
        assertEquals("LineageOS 18.1", romFromLineageVersion("18.1-20261128-UNOFFICIAL-quartz\n"))
    }

    @Test
    fun `an empty or odd lineage version means no ROM`() {
        listOf(null, "", "  \n", "24.0", "nomatch", "not a version", "-20261221").forEach { value ->
            assertEquals(value, null, romFromLineageVersion(value))
        }
    }
}
