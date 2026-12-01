package net.sigmabeta.sage.perfbench.device

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class MetricsTest {
    @Test
    fun framesArePooledAcrossIterations() {
        val metrics = RawMetrics(
            sampled = mapOf(
                FRAME_DURATION_METRIC to listOf(listOf(1.0, 2.0), listOf(3.0)),
                FRAME_OVERRUN_METRIC to listOf(listOf(-1.0, 2.0), listOf(0.0)),
            ),
        )
        val measurement = uiMeasurement("ui.x", emptyList(), metrics)
        assertEquals(listOf(1.0, 2.0, 3.0), measurement.frameCpuMillis)
        assertEquals(listOf(-1.0, 2.0, 0.0), measurement.frameOverrunMillis)
    }

    @Test
    fun traceSectionsUseMedianOfIterationsAndSkipUnrecorded() {
        val metrics = RawMetrics(
            single = mapOf(
                "GridImageSumMs" to listOf(10.0, 30.0, 20.0),
                "GridImageCount" to listOf(4.0, 6.0, 5.0),
            ),
        )
        val sections = uiMeasurement("ui.x", listOf("GridImage", "Missing"), metrics).traceSections
        assertEquals(1, sections.size)
        assertEquals(20.0, sections.single().sumMs)
        assertEquals(5, sections.single().count)
    }

    @Test
    fun startupSamplesComeFromTheFullDisplayMetric() {
        val metrics = RawMetrics(single = mapOf(FULL_DISPLAY_METRIC to listOf(300.0, 250.0)))
        assertEquals(listOf(300.0, 250.0), startupMeasurement("startup.cold", metrics).timeToFirstContentMillis)
    }

    @Test
    fun startupWithoutSamplesFails() {
        assertFailsWith<IllegalStateException> { startupMeasurement("startup.cold", RawMetrics()) }
    }
}
