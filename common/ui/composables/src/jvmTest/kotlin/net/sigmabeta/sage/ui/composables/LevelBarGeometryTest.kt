package net.sigmabeta.sage.ui.composables

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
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

    private fun geometryHiding(
        hidden: Set<Int>,
        vararg values: Double,
        end: Double = 32.0,
    ): LevelBarGeometry = levelBarGeometry(
        visibleLevels = values.withIndex().mapNotNull { (index, value) ->
            if (index in hidden) {
                null
            } else {
                LevelBarGeometryInput(position = index, value = value)
            }
        },
        start = 0.0,
        end = end,
    )

    /** Where the Level passes something: every striped part starts at a crossing. */
    private fun LevelBarLevelGeometry.crossings(): List<Double> =
        parts.filter { it.stripeDirection != null }.map { it.startFraction }

    private fun assertSolid(
        part: LevelBarPartGeometry,
        start: Double,
        end: Double,
    ) {
        assertEquals(start, part.startFraction)
        assertEquals(end, part.endFraction)
        assertNull(part.stripeDirection)
        assertNull(part.tintPosition)
    }

    private fun assertStriped(
        part: LevelBarPartGeometry,
        start: Double,
        end: Double,
        direction: LevelBarStripeDirection,
        tintPosition: Int?,
    ) {
        assertEquals(start, part.startFraction)
        assertEquals(end, part.endFraction)
        assertEquals(direction, part.stripeDirection)
        assertEquals(tintPosition, part.tintPosition)
    }

    @Test
    fun `distinct values map to their place on the bar without overlapping ends`() {
        val result = geometry(8.0, 14.0, 24.0)
        assertEquals(listOf(0, 1, 2), result.levels.map { it.position })
        assertEquals(listOf(0.25, 0.4375, 0.75), result.levels.map { it.endFraction })
        assertTrue(result.levels.all { it.parts.isNotEmpty() })
    }

    @Test
    fun `equal values end at the same place and are not Excess`() {
        val result = geometry(12.0, 12.0)
        assertEquals(listOf(0.375, 0.375), result.levels.map { it.endFraction })
        val higher = result.levels[0]
        assertEquals(emptyList(), higher.crossings())
        assertEquals(1, higher.parts.size)
        assertSolid(higher.parts.single(), 0.0, 0.375)
    }

    @Test
    fun `a value at the start draws nothing`() {
        val result = geometry(0.0, 16.0)
        assertEquals(0.0, result.levels[0].endFraction)
        assertEquals(emptyList(), result.levels[0].crossings())
        assertEquals(emptyList(), result.levels[0].parts)
        assertTrue(result.levels[1].parts.isNotEmpty())
        assertEquals(0.5, result.levels[1].endFraction)
    }

    @Test
    fun `a value below the start draws nothing`() {
        val result = geometry(-4.0, 8.0)
        assertEquals(0.0, result.levels[0].endFraction)
        assertEquals(emptyList(), result.levels[0].crossings())
        assertEquals(emptyList(), result.levels[0].parts)
        assertEquals(0.25, result.levels[1].endFraction)
    }

    @Test
    fun `a non-zero start measures values from the start`() {
        val result = geometry(30.0, 10.0, 50.0, start = 10.0, end = 50.0)
        assertEquals(listOf(0.5, 0.0, 1.0), result.levels.map { it.endFraction })
        val used = result.levels[0]
        assertEquals(listOf(0.0), used.crossings())
        assertEquals(1, used.parts.size)
        assertStriped(used.parts.single(), 0.0, 0.5, LevelBarStripeDirection.Forward, tintPosition = 2)
    }

    @Test
    fun `a non-zero start crosses at a lower Level value`() {
        val result = geometry(30.0, 20.0, start = 10.0, end = 50.0)
        assertEquals(listOf(0.5, 0.25), result.levels.map { it.endFraction })
        val used = result.levels[0]
        assertEquals(listOf(0.25), used.crossings())
        assertEquals(2, used.parts.size)
        assertSolid(used.parts[0], 0.0, 0.25)
        assertStriped(used.parts[1], 0.25, 0.5, LevelBarStripeDirection.Forward, tintPosition = null)
    }

    @Test
    fun `a value past the end extends the scale`() {
        val result = geometry(40.0)
        assertEquals(40.0, result.scaleEnd)
        assertTrue(result.extended)
        assertEquals(0.8, result.endFraction)
        assertEquals(listOf(1.0), result.levels.map { it.endFraction })
        val used = result.levels[0]
        assertEquals(listOf(0.8), used.crossings())
        assertEquals(2, used.parts.size)
        assertSolid(used.parts[0], 0.0, 0.8)
        assertStriped(used.parts[1], 0.8, 1.0, LevelBarStripeDirection.Forward, tintPosition = null)
    }

    @Test
    fun `a lower Level uses the extended scale`() {
        val result = geometry(40.0, 16.0)
        assertEquals(listOf(1.0, 0.4), result.levels.map { it.endFraction })
        val used = result.levels[0]
        assertEquals(listOf(0.4, 0.8), used.crossings())
        assertEquals(3, used.parts.size)
        assertSolid(used.parts[0], 0.0, 0.4)
        assertStriped(used.parts[1], 0.4, 0.8, LevelBarStripeDirection.Forward, tintPosition = null)
        assertStriped(used.parts[2], 0.8, 1.0, LevelBarStripeDirection.Backward, tintPosition = null)
    }

    @Test
    fun `a value equal to the end does not extend the scale`() {
        val result = geometry(32.0)
        assertEquals(32.0, result.scaleEnd)
        assertFalse(result.extended)
        assertEquals(1.0, result.endFraction)
        assertEquals(emptyList(), result.levels[0].crossings())
        assertSolid(result.levels[0].parts.single(), 0.0, 1.0)
    }

    @Test
    fun `one crossing is solid then striped forward`() {
        val result = geometry(25.0, 10.0)
        val used = result.levels[0]
        assertEquals(listOf(0.3125), used.crossings())
        assertEquals(2, used.parts.size)
        assertSolid(used.parts[0], 0.0, 0.3125)
        assertStriped(used.parts[1], 0.3125, 0.78125, LevelBarStripeDirection.Forward, tintPosition = null)
        val reserved = result.levels[1]
        assertEquals(emptyList(), reserved.crossings())
        assertSolid(reserved.parts.single(), 0.0, 0.3125)
    }

    @Test
    fun `two crossings alternate direction and tint each part`() {
        val result = geometry(25.0, 10.0, 20.0)
        val used = result.levels[0]
        assertEquals(listOf(0.3125, 0.625), used.crossings())
        assertEquals(3, used.parts.size)
        assertSolid(used.parts[0], 0.0, 0.3125)
        assertStriped(used.parts[1], 0.3125, 0.625, LevelBarStripeDirection.Forward, tintPosition = 2)
        assertStriped(used.parts[2], 0.625, 0.78125, LevelBarStripeDirection.Backward, tintPosition = null)
    }

    @Test
    fun `a lower Level with its own Excess has its own parts`() {
        val result = geometry(25.0, 20.0, 10.0)
        val used = result.levels[0]
        assertEquals(listOf(0.3125, 0.625), used.crossings())
        assertSolid(used.parts[0], 0.0, 0.3125)
        assertStriped(used.parts[1], 0.3125, 0.625, LevelBarStripeDirection.Forward, tintPosition = 1)
        assertStriped(used.parts[2], 0.625, 0.78125, LevelBarStripeDirection.Backward, tintPosition = null)

        val reserved = result.levels[1]
        assertEquals(listOf(0.3125), reserved.crossings())
        assertEquals(2, reserved.parts.size)
        assertSolid(reserved.parts[0], 0.0, 0.3125)
        assertStriped(reserved.parts[1], 0.3125, 0.625, LevelBarStripeDirection.Forward, tintPosition = null)
    }

    @Test
    fun `crossings past the end and lower Levels alternate together`() {
        val result = geometry(40.0, 10.0, 20.0)
        assertEquals(40.0, result.scaleEnd)
        assertTrue(result.extended)
        assertEquals(0.8, result.endFraction)
        val used = result.levels[0]
        assertEquals(listOf(0.25, 0.5, 0.8), used.crossings())
        assertEquals(4, used.parts.size)
        assertSolid(used.parts[0], 0.0, 0.25)
        assertStriped(used.parts[1], 0.25, 0.5, LevelBarStripeDirection.Forward, tintPosition = 2)
        assertStriped(used.parts[2], 0.5, 0.8, LevelBarStripeDirection.Backward, tintPosition = null)
        assertStriped(used.parts[3], 0.8, 1.0, LevelBarStripeDirection.Forward, tintPosition = null)
    }

    @Test
    fun `a lower Level equal to the end is one crossing with the end`() {
        val result = geometry(40.0, 32.0)
        val used = result.levels[0]
        assertEquals(listOf(0.8), used.crossings())
        assertEquals(2, used.parts.size)
        assertSolid(used.parts[0], 0.0, 0.8)
        assertStriped(used.parts[1], 0.8, 1.0, LevelBarStripeDirection.Forward, tintPosition = null)
    }

    @Test
    fun `equal lower Levels are one crossing and one direction`() {
        val result = geometry(24.0, 10.0, 10.0)
        val used = result.levels[0]
        assertEquals(listOf(0.3125), used.crossings())
        assertEquals(2, used.parts.size)
        assertSolid(used.parts[0], 0.0, 0.3125)
        assertStriped(used.parts[1], 0.3125, 0.75, LevelBarStripeDirection.Forward, tintPosition = null)
    }

    @Test
    fun `negative zero and zero are one crossing`() {
        val result = geometry(5.0, -0.0, start = -10.0, end = 0.0)
        val used = result.levels[0]
        assertEquals(listOf(10.0 / 15.0), used.crossings())
        assertEquals(2, used.parts.size)
        assertSolid(used.parts[0], 0.0, 10.0 / 15.0)
        assertStriped(
            used.parts[1],
            10.0 / 15.0,
            1.0,
            LevelBarStripeDirection.Forward,
            tintPosition = null,
        )
    }

    @Test
    fun `a lower Level at negative zero crosses at a zero start`() {
        val result = geometry(18.0, -0.0, start = 0.0, end = 32.0)
        val used = result.levels[0]
        assertEquals(listOf(0.0), used.crossings())
        assertEquals(1, used.parts.size)
        assertStriped(used.parts.single(), 0.0, 0.5625, LevelBarStripeDirection.Forward, tintPosition = null)
    }

    @Test
    fun `lower Levels at or below the start stripe a higher Level from the start`() {
        val result = geometry(18.0, 0.0, -5.0)
        val used = result.levels[0]
        assertEquals(listOf(0.0), used.crossings())
        assertEquals(1, used.parts.size)
        assertStriped(used.parts.single(), 0.0, 0.5625, LevelBarStripeDirection.Forward, tintPosition = null)
        assertEquals(emptyList(), result.levels[1].parts)
        assertEquals(emptyList(), result.levels[2].parts)
    }

    @Test
    fun `lower Levels below a non-zero start cross at the start`() {
        val result = geometry(30.0, 5.0, start = 10.0, end = 50.0)
        val used = result.levels[0]
        assertEquals(listOf(0.0), used.crossings())
        assertEquals(1, used.parts.size)
        assertStriped(used.parts.single(), 0.0, 0.5, LevelBarStripeDirection.Forward, tintPosition = null)
    }

    @Test
    fun `hiding the Level that caused Excess leaves the higher Level solid`() {
        val result = geometryHiding(setOf(1), 25.0, 10.0)
        assertEquals(listOf(0), result.levels.map { it.position })
        val used = result.levels.single()
        assertEquals(emptyList(), used.crossings())
        assertSolid(used.parts.single(), 0.0, 25.0 / 32.0)
    }

    @Test
    fun `hiding the Level past the end removes the extended scale`() {
        val result = geometryHiding(setOf(0), 40.0, 10.0)
        assertEquals(32.0, result.scaleEnd)
        assertFalse(result.extended)
        assertEquals(1.0, result.endFraction)
        val reserved = result.levels.single()
        assertEquals(1, reserved.position)
        assertEquals(10.0 / 32.0, reserved.endFraction)
        assertSolid(reserved.parts.single(), 0.0, 10.0 / 32.0)
    }

    @Test
    fun `all Levels hidden keeps the bar at its end scale`() {
        val result = geometryHiding(setOf(0, 1, 2), 25.0, 10.0, 20.0)
        assertEquals(32.0, result.scaleEnd)
        assertFalse(result.extended)
        assertEquals(1.0, result.endFraction)
        assertTrue(result.levels.isEmpty())
    }

    @Test
    fun `tint picks the highest priority lower Level reaching the part`() {
        val reservedSuppliesTint = geometry(25.0, 24.0, 20.0).levels[0]
        assertEquals(listOf(0.625, 0.75), reservedSuppliesTint.crossings())
        assertStriped(
            reservedSuppliesTint.parts[1],
            start = 0.625,
            end = 0.75,
            direction = LevelBarStripeDirection.Forward,
            tintPosition = 1,
        )
        assertStriped(
            reservedSuppliesTint.parts[2],
            start = 0.75,
            end = 0.78125,
            direction = LevelBarStripeDirection.Backward,
            tintPosition = null,
        )

        val budgetSuppliesTint = geometry(25.0, 20.0, 24.0).levels[0]
        assertEquals(listOf(0.625, 0.75), budgetSuppliesTint.crossings())
        assertStriped(
            budgetSuppliesTint.parts[1],
            start = 0.625,
            end = 0.75,
            direction = LevelBarStripeDirection.Forward,
            tintPosition = 2,
        )
    }
}
