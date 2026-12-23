package net.sigmabeta.sage.ui.composables

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class LevelBarGeometryTest {
    private fun geometry(
        vararg values: Double,
        start: Double = 0.0,
        end: Double = 32.0,
    ): LevelBarGeometry = levelBarGeometry(
        visibleLevels = values.mapIndexed { index, value ->
            LevelBarGeometryInput(position = index, value = value)
        },
        start = start,
        end = end,
    )

    private fun fractions(vararg values: Double, start: Double = 0.0, end: Double = 32.0): List<Double> =
        geometry(*values, start = start, end = end).levels.map { it.endFraction }

    @Test
    fun `distinct values map to their place on the bar without overlapping ends`() {
        val result = geometry(8.0, 14.0, 24.0)
        assertEquals(listOf(0, 1, 2), result.levels.map { it.position })
        assertEquals(listOf(0.25, 0.4375, 0.75), result.levels.map { it.endFraction })
        assertTrue(result.levels.all { it.draws })
    }

    @Test
    fun `equal values end at the same place`() {
        assertEquals(listOf(0.375, 0.375), fractions(12.0, 12.0))
    }

    @Test
    fun `a value at the start draws nothing`() {
        val result = geometry(0.0, 16.0)
        assertFalse(result.levels[0].draws)
        assertEquals(0.0, result.levels[0].endFraction)
        assertTrue(result.levels[1].draws)
        assertEquals(0.5, result.levels[1].endFraction)
    }

    @Test
    fun `a value below the start draws nothing`() {
        val result = geometry(-4.0, 8.0)
        assertFalse(result.levels[0].draws)
        assertEquals(0.0, result.levels[0].endFraction)
        assertEquals(0.25, result.levels[1].endFraction)
    }

    @Test
    fun `a non-zero start measures values from the start`() {
        assertEquals(
            listOf(0.5, 0.0, 1.0),
            fractions(30.0, 10.0, 50.0, start = 10.0, end = 50.0),
        )
    }

    @Test
    fun `a value past the end stops at the end`() {
        assertEquals(listOf(1.0, 0.5), fractions(40.0, 16.0))
    }
}
