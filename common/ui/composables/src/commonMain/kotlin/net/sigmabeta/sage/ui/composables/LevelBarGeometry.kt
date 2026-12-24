package net.sigmabeta.sage.ui.composables

/**
 * One visible Level handed to [levelBarGeometry].
 *
 * @property position The Level's declared position in the row: 0 is primary, 1 secondary and 2
 *   tertiary. It decides the Level's colour and drawing order.
 * @property value The Level's value, in the same units as the bar's start and end.
 */
internal data class LevelBarGeometryInput(
    val position: Int,
    val value: Double,
)

/**
 * The geometry of a Level Bar's visible Levels, measured left to right from `0` at the start to
 * `1` at the scaled end.
 *
 * @property levels One entry per visible Level, in declared priority order.
 * @property scaleEnd The scale's end value: the larger of the bar's end value and the largest
 *   visible Level.
 * @property endFraction The bar's end value on the scaled bar, from `0` at the start to `1` at the
 *   scaled end.
 * @property extended Whether a visible Level passes the bar's end value and so extends the scale.
 */
internal data class LevelBarGeometry(
    val levels: List<LevelBarLevelGeometry>,
    val scaleEnd: Double,
    val endFraction: Double,
    val extended: Boolean,
)

/**
 * One part of a Level between its start, its crossings and its end.
 *
 * @property startFraction Where the part starts on the scaled bar.
 * @property endFraction Where the part ends on the scaled bar.
 * @property striped `0` when the part is solid and `1` when the colour between its stripes shows
 *   fully; between the two, the Level's own colour partly covers it.
 * @property lean `1` when the stripes lean like `/`, `-1` when they lean like `\`, and between the
 *   two while the directions crossfade.
 * @property tints The visible lower-priority Levels that tint the space between the stripes, lowest
 *   priority first. When empty, the empty colour shows there.
 */
internal data class LevelBarPartGeometry(
    val startFraction: Double,
    val endFraction: Double,
    val striped: Float,
    val lean: Float,
    val tints: List<LevelBarTint>,
)

/** The tint of the Level at [position], at [amount] of its full strength. */
internal data class LevelBarTint(
    val position: Int,
    val amount: Float,
)

/**
 * Where one Level starts, crosses and ends on the bar.
 *
 * @property position The Level's declared position in the row.
 * @property endFraction The Level's end as a fraction of the scaled bar, clamped to `0..1`: a
 *   value at or below the start ends at `0`, and the largest visible Level ends at `1`.
 * @property parts The Level's solid and striped parts in ascending order; empty when the Level
 *   draws nothing.
 */
internal data class LevelBarLevelGeometry(
    val position: Int,
    val endFraction: Double,
    val parts: List<LevelBarPartGeometry>,
)

/**
 * A Level as it is drawn at one moment.
 *
 * @property position The Level's declared position in the row.
 * @property value The Level's drawn end, or where it is on its way there.
 * @property crossing The Level's value on the bar, also while it is hidden: where it starts
 *   stripes and stops tinting in higher Levels.
 * @property shown How far the Level shows, from `0` to `1`. A hidden Level can still show at `0`
 *   while its end shrinks to the start.
 * @property turn How far this Level, as a crossing, turns the stripes of the Levels that pass it.
 */
internal data class LevelBarDrawnLevel(
    val position: Int,
    val value: Double,
    val crossing: Double,
    val shown: Float,
    val turn: Float,
)

/**
 * Works out the geometry of the settled bar for [visibleLevels] against [start] and [end].
 *
 * Only visible Levels are passed in; hidden Levels are the caller's concern.
 */
internal fun levelBarGeometry(
    visibleLevels: List<LevelBarGeometryInput>,
    start: Double,
    end: Double,
): LevelBarGeometry {
    val scaleEnd = maxOf(end, visibleLevels.maxOfOrNull { it.value } ?: end)
    val drawn = visibleLevels.map { level ->
        val turns = levelBarTurnsStripes(level, visibleLevels, start, end)
        LevelBarDrawnLevel(
            position = level.position,
            value = level.value,
            crossing = level.value,
            shown = 1f,
            turn = if (turns) 1f else 0f,
        )
    }
    return LevelBarGeometry(
        levels = drawn.map { levelBarLevelGeometry(it, drawn, start, end, scaleEnd) },
        scaleEnd = scaleEnd,
        endFraction = ((end - start) / (scaleEnd - start)).coerceIn(0.0, 1.0),
        extended = scaleEnd > end,
    )
}

/**
 * Whether [level], as a crossing, turns the stripes of the Levels that pass it. Crossings at the
 * same value turn them once: the bar's end value does it before any Level, and otherwise the
 * highest-priority one of [visibleLevels]. The Level at position 0 is never a crossing, because no
 * Level can pass it.
 */
internal fun levelBarTurnsStripes(
    level: LevelBarGeometryInput,
    visibleLevels: List<LevelBarGeometryInput>,
    start: Double,
    end: Double,
): Boolean {
    val value = maxOf(level.value, start)
    return value != end && visibleLevels.none { higher ->
        higher.position in 1 until level.position && maxOf(higher.value, start) == value
    }
}

/** A value that a Level passes: where it is, how far it shows and how far it turns the stripes. */
private class Crossing(val value: Double, val shown: Float, val turn: Float)

/**
 * The rules of Excess, for settled and moving bars alike: where [level] is solid and striped, how
 * its stripes lean and what tints them.
 *
 * It is solid up to its first crossing. A crossing is the crossing value of a lower-priority
 * Level in [levels] that it passes, or [end] if it passes that; an equal value is not passed, and a
 * value below [start] counts as the start. Every crossing begins a new part, and crossings at the
 * same value leave parts without a width, which are dropped.
 *
 * @param levels Every Level that draws or affects another Level.
 * @param scaleEnd The value at the bar's far edge. A Level past it stops there.
 */
internal fun levelBarLevelGeometry(
    level: LevelBarDrawnLevel,
    levels: List<LevelBarDrawnLevel>,
    start: Double,
    end: Double,
    scaleEnd: Double,
): LevelBarLevelGeometry {
    fun fraction(value: Double): Double = ((maxOf(value, start) - start) / (scaleEnd - start)).coerceIn(0.0, 1.0)

    val lowerLevels = levels.filter { it.position > level.position }
    val crossings = buildList {
        lowerLevels.forEach { lower ->
            if (lower.crossing < level.value && (lower.shown > 0f || lower.turn > 0f)) {
                add(Crossing(maxOf(lower.crossing, start), lower.shown, lower.turn))
            }
        }
        if (level.value > end) add(Crossing(end, shown = 1f, turn = 1f))
    }.sortedBy { it.value }

    val parts = buildList {
        val solidEnd = crossings.firstOrNull()?.value ?: level.value
        add(LevelBarPartGeometry(0.0, fraction(solidEnd), striped = 0f, lean = 1f, tints = emptyList()))
        crossings.forEachIndexed { index, crossing ->
            val passed = crossings.take(index + 1)
            val partEnd = crossings.getOrNull(index + 1)?.value ?: level.value
            add(
                LevelBarPartGeometry(
                    startFraction = fraction(crossing.value),
                    endFraction = fraction(partEnd),
                    striped = passed.maxOf { it.shown },
                    lean = levelBarLean(passed.map { it.turn }),
                    tints = partTints(lowerLevels, partEnd),
                ),
            )
        }
    }
    return LevelBarLevelGeometry(
        position = level.position,
        endFraction = fraction(level.value),
        parts = parts.filter { it.endFraction > it.startFraction },
    )
}

/** Those of [lowerLevels] that reach [partEnd], down to the first one that covers the rest. */
private fun partTints(lowerLevels: List<LevelBarDrawnLevel>, partEnd: Double): List<LevelBarTint> {
    val reaching = lowerLevels
        .filter { it.crossing >= partEnd && it.shown > 0f }
        .map { LevelBarTint(it.position, it.shown) }
    val covering = reaching.indexOfFirst { it.amount >= 1f }
    return (if (covering < 0) reaching else reaching.take(covering + 1)).asReversed()
}

/**
 * How the stripes lean after passing crossings with these [turns]: `1` for `/` and `-1` for `\`.
 * The first crossing keeps `/`, each further one flips it, and a partial turn lies in between.
 */
internal fun levelBarLean(turns: List<Float>): Float {
    val noTurn = turns.fold(1f) { product, turn -> product * (1f - turn) }
    val flips = turns.fold(1f) { product, turn -> product * (1f - 2f * turn) }
    return 2f * noTurn - flips
}
