package net.sigmabeta.sage.perfbench

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class UiReportTest {
    @Test
    fun `percentile interpolates between the two bracketing samples`() {
        val sorted = listOf(10.0, 20.0, 30.0, 40.0)

        assertEquals(25.0, percentile(sorted, 50), TOLERANCE)
        assertEquals(37.0, percentile(sorted, 90), TOLERANCE)
        assertEquals(39.7, percentile(sorted, 99), TOLERANCE)
    }

    @Test
    fun `percentile of 0 and 100 are the extremes, a single sample is itself, out-of-range clamps`() {
        val sorted = listOf(10.0, 20.0, 30.0, 40.0)

        assertEquals(10.0, percentile(sorted, 0), TOLERANCE)
        assertEquals(40.0, percentile(sorted, 100), TOLERANCE)
        assertEquals(7.0, percentile(listOf(7.0), 0), TOLERANCE)
        assertEquals(7.0, percentile(listOf(7.0), 50), TOLERANCE)
        assertEquals(7.0, percentile(listOf(7.0), 100), TOLERANCE)
        assertEquals(10.0, percentile(sorted, -5), TOLERANCE)
        assertEquals(40.0, percentile(sorted, 250), TOLERANCE)
    }

    @Test
    fun `jank percent is the share of frames that missed their deadline`() {
        assertEquals(50.0, jankPercent(listOf(1.0, -2.0, 0.0, 3.0)), TOLERANCE)
        assertEquals(0.0, jankPercent(listOf(-1.0, -2.0)), TOLERANCE)
        assertEquals(100.0, jankPercent(listOf(0.5)), TOLERANCE)
    }

    @Test
    fun `a frame exactly at the budget is not slow, one just over it is`() {
        assertEquals(0.0, slowFramePercent(listOf(FRAME_BUDGET_60HZ_MS)), TOLERANCE)
        assertEquals(100.0, slowFramePercent(listOf(FRAME_BUDGET_60HZ_MS + 0.001)), TOLERANCE)
    }

    @Test
    fun `slow frame percent is the share of frames over the budget`() {
        val budget = FRAME_BUDGET_60HZ_MS

        assertEquals(0.0, slowFramePercent(listOf(1.0, 8.0, budget)), TOLERANCE)
        assertEquals(100.0, slowFramePercent(listOf(budget * 2, budget * 3)), TOLERANCE)
        val mixed = listOf(1.0, budget * 2, 1.0, budget * 2, 1.0, 1.0, budget * 2, 1.0)
        assertEquals(37.5, slowFramePercent(mixed), TOLERANCE)
    }

    @Test(expected = IllegalArgumentException::class)
    fun `slow frame percent of an empty list is rejected`() {
        slowFramePercent(emptyList())
    }

    @Test
    fun `ui result reports frame percentiles, frame count, jank, and trace sums`() {
        val result = uiResult(
            UiMeasurement(
                scenario = "ui.home_scroll",
                frameCpuMillis = listOf(10.0, 20.0, 30.0, 40.0),
                frameOverrunMillis = listOf(1.0, -2.0, 0.0, 3.0),
                traceSections = listOf(
                    TraceSectionMeasurement(name = "GridImage", sumMs = 12.5, count = 7),
                    TraceSectionMeasurement(name = "CrossfadeImage", sumMs = 8.0, count = 7),
                ),
            ),
        )

        assertEquals("ui.home_scroll", result.scenario)
        assertEquals(4, result.frames)
        assertEquals(25.0, result.frameP50Ms, TOLERANCE)
        assertEquals(37.0, result.frameP90Ms, TOLERANCE)
        assertEquals(39.7, result.frameP99Ms, TOLERANCE)
        assertEquals(50.0, result.jankPercent!!, TOLERANCE)
        assertEquals(
            listOf(
                TraceSectionSum(name = "GridImage", sumMs = 12.5, count = 7),
                TraceSectionSum(name = "CrossfadeImage", sumMs = 8.0, count = 7),
            ),
            result.traceSections,
        )
    }

    @Test
    fun `jank percent is null when no overrun samples were captured`() {
        val result = uiResult(
            UiMeasurement(
                scenario = "ui.home_scroll",
                frameCpuMillis = listOf(5.0),
                frameOverrunMillis = emptyList(),
            ),
        )

        assertNull(result.jankPercent)
    }

    @Test
    fun `ui result reports a slow-frame share and its budget without overrun samples`() {
        val result = uiResult(
            UiMeasurement(
                scenario = "ui.home_scroll",
                frameCpuMillis = listOf(8.0, 10.0, 18.0, 40.0),
                frameOverrunMillis = emptyList(),
            ),
        )

        assertNull(result.jankPercent)
        assertEquals(50.0, result.slowFramePercent!!, TOLERANCE)
        assertEquals(FRAME_BUDGET_60HZ_MS, result.frameBudgetMs!!, TOLERANCE)
    }

    private companion object {
        const val TOLERANCE = 1e-9
    }
}
