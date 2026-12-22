package net.sigmabeta.sage.telemetry

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals

class TelemetryDetailTest {
    @Test
    fun `a single enum value is its name in lower snake case`() {
        assertEquals("shuffle", TelemetryDetail.of(Sample.SHUFFLE).wireValue)
        assertEquals("camel_case", TelemetryDetail.of(Sample.CamelCase).wireValue)
        assertEquals("a_b_c", TelemetryDetail.of(Sample.A_B_C).wireValue)
    }

    @Test
    fun `a boolean is on or off`() {
        assertEquals("on", TelemetryDetail.of(true).wireValue)
        assertEquals("off", TelemetryDetail.of(false).wireValue)
    }

    @Test
    fun `a name and a value are joined by an equals sign`() {
        assertEquals("a_b_c=shuffle", TelemetryDetail.of(Sample.A_B_C, Sample.SHUFFLE).wireValue)
        assertEquals("shuffle=on", TelemetryDetail.of(Sample.SHUFFLE, true).wireValue)
        assertEquals("shuffle=off", TelemetryDetail.of(Sample.SHUFFLE, false).wireValue)
    }

    @Test
    fun `details compare by what they send`() {
        assertEquals(TelemetryDetail.of(Sample.SHUFFLE, true), TelemetryDetail.of(Sample.SHUFFLE, true))
        assertNotEquals(TelemetryDetail.of(Sample.SHUFFLE, true), TelemetryDetail.of(Sample.SHUFFLE, false))
    }

    private enum class Sample {
        SHUFFLE,
        CamelCase,
        A_B_C,
    }
}
