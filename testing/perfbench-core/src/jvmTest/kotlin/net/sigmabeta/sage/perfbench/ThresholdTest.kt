package net.sigmabeta.sage.perfbench

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class ThresholdTest {
    @Test
    fun `the default threshold is 0_95`() {
        assertEquals(0.95, DEFAULT_REGRESSION_THRESHOLD, 0.0)
        assertEquals(3, DEFAULT_RECORD_PASSES)
    }

    @Test
    fun `a ratio below the threshold is a regression and one at or above it is not`() {
        // baseline 10 ÷ current 10.6 ≈ 0.943; baseline 10 ÷ current 10.5 ≈ 0.952
        assertTrue(compared(10.6).regressed)
        assertFalse(compared(10.5).regressed)
        assertFalse(compared(10.0).regressed)
    }

    @Test
    fun `the threshold is configurable`() {
        assertFalse(compared(10.6, threshold = 0.9).regressed)
        assertTrue(compared(10.5, threshold = 0.99).regressed)
        assertEquals(0.99, compared(10.5, threshold = 0.99).threshold, 0.0)
    }

    @Test
    fun `a non-positive threshold is rejected`() {
        assertThrows(IllegalArgumentException::class.java) { compared(10.0, threshold = 0.0) }
    }

    private fun compared(currentP50: Double, threshold: Double = DEFAULT_REGRESSION_THRESHOLD): DiffReport =
        assertIs<DiffOutcome.Compared>(compareRuns(run(10.0), run(currentP50), threshold)).report

    private fun run(p50: Double) = PerfResult(
        generated = "g",
        config = PerfConfig(listOf("a")),
        machine = DeviceFingerprint("Google", "Pixel 8", "AP1A", "arm64-v8a", "none", "0.1.0"),
        axes = mapOf("ui" to UiAxis(UiAxisConfig(5), listOf(UiResult("a", 10, p50, p50, p50)))),
    )
}
