package net.sigmabeta.sage.ui.composables

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class LevelBarFrameTest {
    private fun targets(
        vararg values: Double,
        hidden: Set<Int> = emptySet(),
        start: Double = 0.0,
        end: Double = 32.0,
    ): LevelBarMotionTargets = levelBarMotionTargets(
        levels = values.mapIndexed { index, value -> LevelBarMotionInput(value, visible = index !in hidden) },
        start = start,
        end = end,
    )

    private fun frame(vararg levels: LevelBarLevelValues, scale: Float = 1f, divider: Float = 0f): LevelBarFrame =
        levelBarFrame(levels.toList(), scale, divider)

    private fun level(
        end: Float,
        shown: Float = 1f,
        turn: Float = 1f,
        crossing: Float = end,
    ) = LevelBarLevelValues(end = end, crossing = crossing, shown = shown, turn = turn)

    @Test
    fun `lean switches direction with each crossing`() {
        assertEquals(1f, levelBarLean(emptyList()))
        assertEquals(1f, levelBarLean(listOf(1f)))
        assertEquals(-1f, levelBarLean(listOf(1f, 1f)))
        assertEquals(1f, levelBarLean(listOf(1f, 1f, 1f)))
    }

    @Test
    fun `lean ignores a crossing that does not turn`() {
        assertEquals(1f, levelBarLean(listOf(0f)))
        assertEquals(1f, levelBarLean(listOf(1f, 0f)))
        assertEquals(-1f, levelBarLean(listOf(1f, 0f, 1f)))
    }

    @Test
    fun `lean moves smoothly between the directions`() {
        assertEquals(1f, levelBarLean(listOf(0.5f)), "the only crossing never turns the stripes back")
        assertEquals(0.5f, levelBarLean(listOf(1f, 0.25f)), ABSOLUTE)
        assertEquals(0f, levelBarLean(listOf(1f, 0.5f)), ABSOLUTE)
        assertEquals(-0.5f, levelBarLean(listOf(1f, 0.75f)), ABSOLUTE)
        assertEquals(0f, levelBarLean(listOf(1f, 1f, 0.5f)), ABSOLUTE)
        assertEquals(0.5f, levelBarLean(listOf(0.5f, 0.5f)), ABSOLUTE)
    }

    @Test
    fun `targets measure each Level from the start and extend the scale to the largest visible one`() {
        val result = targets(50.0, 20.0, 5.0, start = 10.0, end = 30.0)
        assertEquals(listOf(2f, 0.5f, 0f), result.levels.map { it.end })
        assertEquals(listOf(2f, 0.5f, 0f), result.levels.map { it.crossing })
        val hidden = targets(50.0, 20.0, 5.0, hidden = setOf(0), start = 10.0, end = 30.0)
        assertEquals(0f, hidden.levels.first().end)
        assertEquals(2f, hidden.levels.first().crossing, "a hidden Level keeps its crossing target")
        assertEquals(1f, hidden.scale)
        assertEquals(0f, targets(32.0).divider)
    }

    @Test
    fun `an extension too small for a Float still extends the scale`() {
        val result = targets(32.0 + 1e-9)
        assertTrue(result.scale > 1f)
        assertEquals(1f, result.divider)
    }

    @Test
    fun `turn follows visibility and counts equal crossings once`() {
        fun turns(vararg values: Double, hidden: Set<Int> = emptySet()) =
            targets(*values, hidden = hidden).levels.drop(1).map { it.turn }
        assertEquals(listOf(1f, 1f), turns(25.0, 10.0, 20.0))
        assertEquals(listOf(1f, 0f), turns(25.0, 10.0, 20.0, hidden = setOf(2)))
        assertEquals(listOf(1f, 0f), turns(25.0, 10.0, 10.0), "the higher-priority one keeps the turn")
        assertEquals(listOf(0f, 1f), turns(25.0, 10.0, 10.0, hidden = setOf(1)))
        assertEquals(listOf(1f, 0f), turns(25.0, 0.0, -0.0), "signed zero is one value")
        assertEquals(listOf(1f, 0f), turns(25.0, -3.0, -5.0), "below the start counts as the start")
        assertEquals(listOf(1f, 1f), turns(20.0, 40.0, 20.0), "the highest-priority Level is never a crossing")
    }

    @Test
    fun `a crossing at the end value turns the stripes once`() {
        val result = targets(40.0, 32.0)
        val parts = levelBarFrame(result).levels.first().parts
        assertEquals(listOf(1f, 1f), parts.map { it.lean })
        assertEquals(1f, levelBarLean(listOf(result.levels[1].turn, 1f)))
    }

    @Test
    fun `at its targets a frame matches the settled geometry`() {
        val tables = listOf(
            listOf(25.0, 10.0, 20.0), listOf(8.0, 14.0, 24.0), listOf(40.0, 10.0, 20.0), listOf(40.0),
            listOf(40.0, 32.0, 20.0), listOf(20.0, 40.0, 20.0), listOf(25.0, 10.0, 10.0), listOf(18.0, 0.0, -4.0),
            listOf(0.0, 12.0), listOf(12.0, 12.0), listOf(33.0, 40.0, 32.0), listOf(64.0, 40.0, 36.0),
        )
        val hiddenSets = listOf(emptySet(), setOf(0), setOf(1), setOf(2), setOf(0, 1, 2))
        tables.forEach { values ->
            hiddenSets.forEach { hidden ->
                val targets = targets(*values.toDoubleArray(), hidden = hidden)
                val moving = levelBarFrame(targets.levels, targets.scale, targets.divider)
                assertSameFrame("$values hiding $hidden", levelBarFrame(targets), moving)
            }
        }
    }

    private fun assertSameFrame(case: String, settled: LevelBarFrame, moving: LevelBarFrame) {
        assertEquals(settled.endFraction, moving.endFraction, ABSOLUTE_DOUBLE, case)
        assertEquals(settled.divider, moving.divider, case)
        assertEquals(settled.levels.map { it.position }, moving.levels.map { it.position }, case)
        settled.levels.zip(moving.levels).forEach { (expected, actual) ->
            assertEquals(expected.endFraction, actual.endFraction, ABSOLUTE_DOUBLE, case)
            assertEquals(expected.parts.size, actual.parts.size, "$case: ${expected.parts} ${actual.parts}")
            expected.parts.zip(actual.parts).forEach { (wanted, part) ->
                assertEquals(wanted.startFraction, part.startFraction, ABSOLUTE_DOUBLE, case)
                assertEquals(wanted.endFraction, part.endFraction, ABSOLUTE_DOUBLE, case)
                val samePlace = part.copy(startFraction = wanted.startFraction, endFraction = wanted.endFraction)
                assertEquals(wanted, samePlace, case)
            }
        }
    }

    @Test
    fun `stripes begin exactly where a moving Level passes a crossing`() {
        val before = frame(level(0.5f), level(0.625f)).levels.first()
        assertEquals(listOf(0f), before.parts.map { it.striped })
        val after = frame(level(0.75f), level(0.625f)).levels.first()
        assertEquals(listOf(0.0 to 0.625, 0.625 to 0.75), after.parts.map { it.startFraction to it.endFraction })
        assertEquals(listOf(0f, 1f), after.parts.map { it.striped })
    }

    @Test
    fun `striped amount is the largest shown among the crossings passed so far`() {
        val parts = frame(level(0.75f), level(0.25f, shown = 0.3f, turn = 0.3f), level(0.5f)).levels.first().parts
        assertEquals(listOf(0f, 0.3f, 1f), parts.map { it.striped })
        val past = frame(level(1.25f), level(0.25f, shown = 0.3f, turn = 0.3f), scale = 1.25f).levels.first().parts
        assertEquals(listOf(0f, 0.3f, 1f), past.map { it.striped }, "the end value counts as fully shown")
    }

    @Test
    fun `a fading crossing turns the stripes back smoothly`() {
        val parts = frame(level(0.75f), level(0.25f), level(0.5f, shown = 0.5f, turn = 0.5f)).levels.first().parts
        assertEquals(listOf(1f, 0f), parts.drop(1).map { it.lean })
        assertEquals(listOf(1f, 1f), parts.drop(1).map { it.striped })
    }

    @Test
    fun `tints fade with the Level that supplies them`() {
        fun tints(shown: Float) =
            frame(level(1f), level(0.75f, shown = shown), level(0.5f), level(0.25f)).levels.first().parts[1].tints
        assertEquals(listOf(LevelBarTint(1, 1f)), tints(1f), "a fully shown tint covers the ones below it")
        assertEquals(listOf(LevelBarTint(2, 1f), LevelBarTint(1, 0.4f)), tints(0.4f), "lowest priority first")
        assertEquals(listOf(LevelBarTint(2, 1f)), tints(0f))
    }

    @Test
    fun `a higher Level depends on a lower Level's crossing and never its end`() {
        fun used(end: Float, crossing: Float, shown: Float = 0.4f, turn: Float = 0.4f) =
            frame(
                level(25f / 32f),
                level(10f / 32f),
                level(end = end, crossing = crossing, shown = shown, turn = turn),
            ).levels.first()

        val reference = used(end = 20f / 32f, crossing = 20f / 32f)
        listOf(0f, 0.05f, 0.2f, 0.4f, 20f / 32f).forEach { end ->
            assertEquals(reference, used(end = end, crossing = 20f / 32f), "Budget ends at $end")
        }
    }

    @Test
    fun `showing and hiding Budget changes the higher Level's stripes smoothly`() {
        val used = 25f / 32f
        val reserved = 10f / 32f
        val budget = 20f / 32f
        fun usedParts(end: Float, shown: Float): List<LevelBarPartGeometry> = frame(
            level(used),
            level(reserved),
            level(end = end, crossing = budget, shown = shown, turn = shown),
        ).levels.first().parts

        (1..20).forEach { step ->
            val amount = step / 20f
            listOf(usedParts(end = budget * amount, shown = amount), usedParts(end = budget, shown = amount))
                .forEach { parts ->
                    val middle = parts[1]
                    assertEquals(reserved.toDouble(), middle.startFraction, ABSOLUTE_DOUBLE)
                    assertEquals(budget.toDouble(), middle.endFraction, ABSOLUTE_DOUBLE)
                    assertEquals(1f, middle.striped)
                    assertEquals(1f, middle.lean)
                    assertEquals(listOf(LevelBarTint(2, amount)), middle.tints)
                }
        }
        val hidden = usedParts(end = 0f, shown = 0f)
        assertEquals(
            listOf(0.0 to reserved.toDouble(), reserved.toDouble() to used.toDouble()),
            hidden.map { it.startFraction to it.endFraction },
        )
    }

    @Test
    fun `a crossing changed while hidden is at its new value on the first shown frame`() {
        val used = frame(
            level(28f / 32f),
            level(end = 2f / 32f, crossing = 20f / 32f, shown = 0.01f, turn = 0.01f),
        ).levels.first()
        assertEquals(
            listOf(0.0 to 20.0 / 32.0, 20.0 / 32.0 to 28.0 / 32.0),
            used.parts.map { it.startFraction to it.endFraction },
        )
    }

    @Test
    fun `a hidden Level is drawn while it shrinks and a visible one at the start still crosses`() {
        val absent = frame(level(0f, shown = 0f, turn = 0f), level(0.25f))
        assertEquals(listOf(1), absent.levels.map { it.position }, "hidden with end 0 is absent")

        val shrinking = frame(level(0.5f, shown = 0f, turn = 0f), level(0.25f))
        assertEquals(listOf(0, 1), shrinking.levels.map { it.position }, "hidden with end above 0 is still drawn")
        assertEquals(0.5, shrinking.levels.first().endFraction)

        val crossing = frame(level(0.75f), level(0f, shown = 1f, turn = 1f)).levels.first()
        assertEquals(0.0 to 0.75, crossing.parts.single().startFraction to crossing.parts.single().endFraction)
        assertEquals(1f, crossing.parts.single().striped)

        val hiddenCrossing = frame(level(0.75f), level(0.25f, shown = 0f, turn = 0f)).levels.first()
        val alone = frame(level(0.75f)).levels.first()
        assertEquals(
            alone.parts.single(),
            hiddenCrossing.parts.single(),
            "a crossing that is fully hidden has no effect",
        )
    }

    @Test
    fun `positions share the scale and never leave the bar`() {
        val result = frame(level(1.25f), level(0.5f), scale = 1.25f, divider = 0.5f)
        assertEquals(listOf(1.0, 0.4), result.levels.map { it.endFraction })
        assertEquals(0.8, result.endFraction)
        val early = frame(level(1.25f, shown = 0.1f), scale = 1f)
        assertEquals(1.0, early.levels.single().endFraction, "a Level past the drawn scale stops at the bar's end")
        assertEquals(1.0, early.endFraction, "the end value has not moved yet")
        val overshoot = frame(level(-0.01f), level(0.5f), scale = 0.99f)
        assertEquals(1.0, overshoot.endFraction)
        assertEquals(listOf(0.0, 0.5), overshoot.levels.map { it.endFraction })
        assertTrue(overshoot.levels.first().parts.isEmpty())
    }

    @Test
    fun `the stripe phase continues across each crossing`() {
        val parts = levelBarFrame(targets(25.0, 10.0, 20.0)).levels.first()
        val spans = levelBarPartSpans(parts, barWidth = 320f)
        assertEquals(listOf(0f to 100f, 100f to 200f, 200f to 250f), spans.map { it.startX to it.endX })
        assertEquals(listOf(0f, 100f, 200f), spans.map { it.phase })
        val three = frame(level(1.25f), level(0.25f), level(0.5f), scale = 1.25f).levels.first()
        assertEquals(
            listOf(0f, 80f, 160f, 0f),
            levelBarPartSpans(three, barWidth = 400f).map { it.phase },
            "after a backward part the phase has come back by its width",
        )
    }

    @Test
    fun `the stripe phase advances by the lean during a direction switch`() {
        val level = LevelBarLevelGeometry(
            position = 0,
            endFraction = 1.0,
            parts = listOf(
                LevelBarPartGeometry(0.0, 0.5, striped = 1f, lean = 0.5f, tints = emptyList()),
                LevelBarPartGeometry(0.5, 1.0, striped = 1f, lean = -1f, tints = emptyList()),
            ),
        )
        assertEquals(listOf(0f, 50f), levelBarPartSpans(level, barWidth = 200f).map { it.phase })
    }

    @Test
    fun `a part that rounds to nothing is left out`() {
        val level = frame(level(0.5f), level(0.4999f)).levels.first()
        assertEquals(1, levelBarPartSpans(level, barWidth = 100f).size)
    }

    private companion object {
        const val ABSOLUTE = 1e-6f
        const val ABSOLUTE_DOUBLE = 1e-6
    }
}
