package net.sigmabeta.sage.perfbench.device

import kotlin.test.Test
import kotlin.test.assertEquals

class ThermalStatusTest {
    @Test
    fun namesEveryPlatformStatus() {
        val names = listOf("none", "light", "moderate", "severe", "critical", "emergency", "shutdown")
        names.forEachIndexed { status, name -> assertEquals(name, thermalStatusName(status)) }
    }

    @Test
    fun anythingElseIsUnknown() {
        assertEquals("unknown", thermalStatusName(-1))
        assertEquals("unknown", thermalStatusName(7))
    }
}
