package net.sigmabeta.sage.perfbench.device

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class BenchArgsTest {
    @Test
    fun defaultsWhenAbsent() {
        val args = BenchArgs.parse(emptyMap())
        assertEquals(5, args.iterations)
        assertEquals(null, args.scenario)
        assertTrue(args.runs("anything"))
    }

    @Test
    fun readsExactArgumentNames() {
        val args = BenchArgs.parse(
            mapOf(
                "net.sigmabeta.sage.perfbench.iterations" to "7",
                "net.sigmabeta.sage.perfbench.scenario" to "ui.home_scroll",
            ),
        )
        assertEquals(7, args.iterations)
        assertTrue(args.runs("ui.home_scroll"))
        assertFalse(args.runs("ui.other"))
    }

    @Test
    fun blankValuesCountAsAbsent() {
        val args = BenchArgs.parse(mapOf(ITERATIONS_ARG to " ", SCENARIO_ARG to ""))
        assertEquals(BenchArgs(), args)
    }

    @Test
    fun rejectsBadIterations() {
        assertFailsWith<IllegalArgumentException> { BenchArgs.parse(mapOf(ITERATIONS_ARG to "many")) }
        assertFailsWith<IllegalArgumentException> { BenchArgs.parse(mapOf(ITERATIONS_ARG to "0")) }
    }

    @Test
    fun legacyScenarioArgumentStillWorks() {
        val args = BenchArgs.parse(mapOf("scenario" to "ui.grid_of_images_scroll"))
        assertEquals("ui.grid_of_images_scroll", args.scenario)
    }

    @Test
    fun longScenarioArgumentWinsOverLegacy() {
        val args = BenchArgs.parse(mapOf("scenario" to "old", SCENARIO_ARG to "new"))
        assertEquals("new", args.scenario)
    }

    @Test
    fun blankLongArgumentFallsBackToLegacy() {
        assertEquals("old", BenchArgs.parse(mapOf("scenario" to "old", SCENARIO_ARG to " ")).scenario)
    }
}
