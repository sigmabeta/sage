package net.sigmabeta.sage.ui.composables

/** One Level handed to [levelBarMotionTargets], in declared order. */
internal data class LevelBarMotionInput(
    val value: Double,
    val visible: Boolean,
)

/**
 * The animated values of one Level, or their targets.
 *
 * @property end The Level's value as a fraction from the bar's start to its end value, not below 0
 *   and above 1 when the Level passes the end value.
 * @property shown `1` when the Level is visible and `0` when it is hidden.
 * @property turn How far this Level, as a crossing, turns the stripes of the Levels that pass it.
 */
internal data class LevelBarLevelValues(
    val end: Float,
    val shown: Float,
    val turn: Float,
)

/**
 * What the bar's animated values move towards.
 *
 * @property levels One entry per declared Level, hidden ones included.
 * @property scale The scale's end as a fraction of the bar's end value: 1, or above 1 when a
 *   visible Level extends the scale.
 * @property geometry The exact geometry the bar settles on.
 */
internal data class LevelBarMotionTargets(
    val levels: List<LevelBarLevelValues>,
    val scale: Float,
    val geometry: LevelBarGeometry,
) {
    /** `1` when the settled bar shows the divider, otherwise `0`. */
    val divider: Float get() = if (geometry.extended) 1f else 0f
}

/**
 * Everything one frame of the bar draws, measured from `0` at the start to `1` at the drawn
 * scale's end.
 *
 * @property levels The Levels that are at least partly shown, in declared priority order.
 * @property endFraction Where the bar's end value is on the drawn scale.
 * @property extended Whether the drawn scale reaches past the bar's end value.
 * @property divider The divider's opacity.
 */
internal data class LevelBarFrame(
    val levels: List<LevelBarFrameLevel>,
    val endFraction: Double,
    val extended: Boolean,
    val divider: Float,
)

/** One Level in a [LevelBarFrame]; [parts] is empty when it draws nothing. */
internal data class LevelBarFrameLevel(
    val position: Int,
    val endFraction: Double,
    val shown: Float,
    val parts: List<LevelBarFramePart>,
)

/**
 * One part of a Level between its start, its crossings and its end.
 *
 * @property striped `0` when the part is solid and `1` when the colour between its stripes shows
 *   fully; between the two, the Level's own colour partly covers it.
 * @property lean `1` when the stripes lean like `/`, `-1` when they lean like `\`, and between the
 *   two while the directions crossfade.
 * @property tints The lower-priority Levels that tint the space between the stripes, lowest
 *   priority first.
 */
internal data class LevelBarFramePart(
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

/** A [part] in whole pixels from the bar's start, with the running stripe [phase] at [startX]. */
internal data class LevelBarPartSpan(
    val part: LevelBarFramePart,
    val startX: Float,
    val endX: Float,
    val phase: Float,
)

/** Works out what the animated values of [levels] move towards on a bar from [start] to [end]. */
internal fun levelBarMotionTargets(
    levels: List<LevelBarMotionInput>,
    start: Double,
    end: Double,
): LevelBarMotionTargets {
    val geometry = levelBarGeometry(
        visibleLevels = levels.mapIndexedNotNull { position, level ->
            if (level.visible) LevelBarGeometryInput(position, level.value) else null
        },
        start = start,
        end = end,
    )
    fun fraction(value: Double): Float = ((value - start) / (end - start)).coerceIn(0.0, MAX_FRACTION).toFloat()
    return LevelBarMotionTargets(
        levels = levels.mapIndexed { position, level ->
            LevelBarLevelValues(
                end = fraction(level.value),
                shown = if (level.visible) 1f else 0f,
                turn = if (level.visible && !sharesCrossing(levels, position, start, end)) 1f else 0f,
            )
        },
        scale = if (geometry.extended) fraction(geometry.scaleEnd).coerceAtLeast(MIN_EXTENDED_SCALE) else 1f,
        geometry = geometry,
    )
}

/**
 * Whether the crossing at [position] has the same value as one that already turns the stripes: the
 * bar's end value, or a visible Level of higher priority. The highest-priority Level is never a
 * crossing, because no Level can pass it.
 */
private fun sharesCrossing(
    levels: List<LevelBarMotionInput>,
    position: Int,
    start: Double,
    end: Double,
): Boolean {
    val value = maxOf(levels[position].value, start)
    return value == end || (1 until position).any { higher ->
        levels[higher].visible && maxOf(levels[higher].value, start) == value
    }
}

/** The frame of a bar whose values have all reached [targets], with exact positions. */
internal fun levelBarFrame(targets: LevelBarMotionTargets): LevelBarFrame {
    val geometry = targets.geometry
    return LevelBarFrame(
        levels = geometry.levels.map { level ->
            LevelBarFrameLevel(
                position = level.position,
                endFraction = level.endFraction,
                shown = 1f,
                parts = level.parts.map { part ->
                    LevelBarFramePart(
                        startFraction = part.startFraction,
                        endFraction = part.endFraction,
                        striped = if (part.stripeDirection == null) 0f else 1f,
                        lean = if (part.stripeDirection == LevelBarStripeDirection.Backward) -1f else 1f,
                        tints = listOfNotNull(part.tintPosition?.let { LevelBarTint(it, 1f) }),
                    )
                },
            )
        },
        endFraction = geometry.endFraction,
        extended = geometry.extended,
        divider = targets.divider,
    )
}

/**
 * The frame of a bar whose animated values are [levels], [scale] and [divider] right now.
 *
 * A Level that lies past the drawn scale, such as one fading in while the scale still extends to
 * it, stops at the bar's end.
 */
internal fun levelBarFrame(
    levels: List<LevelBarLevelValues>,
    scale: Float,
    divider: Float,
): LevelBarFrame {
    val drawnScale = scale.toDouble().coerceAtLeast(1.0)
    return LevelBarFrame(
        levels = levels.mapIndexedNotNull { position, level ->
            if (level.shown > 0f) frameLevel(levels, position, drawnScale) else null
        },
        endFraction = 1.0 / drawnScale,
        extended = drawnScale > 1.0,
        divider = divider,
    )
}

/** A value that a Level passes: where it is, how far it shows and how far it turns the stripes. */
private class Crossing(val end: Float, val shown: Float, val turn: Float)

private fun frameLevel(
    levels: List<LevelBarLevelValues>,
    position: Int,
    drawnScale: Double,
): LevelBarFrameLevel {
    val level = levels[position]
    fun fraction(end: Float): Double = (end / drawnScale).coerceIn(0.0, 1.0)

    val crossings = buildList {
        levels.drop(position + 1).forEach { lower ->
            if (lower.shown > 0f && lower.end < level.end) {
                add(Crossing(lower.end.coerceAtLeast(0f), lower.shown, lower.turn))
            }
        }
        if (level.end > 1f) add(Crossing(end = 1f, shown = 1f, turn = 1f))
    }.sortedBy { it.end }

    val parts = buildList {
        val solidEnd = crossings.firstOrNull()?.end ?: level.end
        add(LevelBarFramePart(0.0, fraction(solidEnd), striped = 0f, lean = 1f, tints = emptyList()))
        crossings.forEachIndexed { index, crossing ->
            val passed = crossings.take(index + 1)
            val partEnd = crossings.getOrNull(index + 1)?.end ?: level.end
            add(
                LevelBarFramePart(
                    startFraction = fraction(crossing.end),
                    endFraction = fraction(partEnd),
                    striped = passed.maxOf { it.shown },
                    lean = levelBarLean(passed.map { it.turn }),
                    tints = partTints(levels, position, partEnd),
                ),
            )
        }
    }
    return LevelBarFrameLevel(
        position = position,
        endFraction = fraction(level.end),
        shown = level.shown,
        parts = parts.filter { it.endFraction > it.startFraction },
    )
}

/** The Levels below [position] that reach [partEnd], down to the first one that covers the rest. */
private fun partTints(
    levels: List<LevelBarLevelValues>,
    position: Int,
    partEnd: Float,
): List<LevelBarTint> {
    val reaching = (position + 1..levels.lastIndex)
        .filter { levels[it].shown > 0f && levels[it].end >= partEnd }
        .map { LevelBarTint(it, levels[it].shown) }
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

/**
 * The parts of [level] in whole pixels on a bar [barWidth] wide, leaving out those too narrow to
 * draw. The stripe phase starts as the distance from the bar's start and advances by the lean, so
 * stripes meet where two parts do.
 */
internal fun levelBarPartSpans(level: LevelBarFrameLevel, barWidth: Float): List<LevelBarPartSpan> {
    var phase: Float? = null
    return level.parts.mapNotNull { part ->
        val startX = levelBarPixel(part.startFraction, barWidth)
        val endX = levelBarPixel(part.endFraction, barWidth)
        if (endX <= startX) {
            null
        } else {
            val startPhase = phase ?: startX
            phase = startPhase + part.lean * (endX - startX)
            LevelBarPartSpan(part, startX, endX, startPhase)
        }
    }
}

/** The whole pixel nearest [fraction] of a bar [barWidth] wide. */
internal fun levelBarPixel(fraction: Double, barWidth: Float): Float =
    kotlin.math.round(fraction * barWidth.toDouble()).toFloat().coerceIn(0f, barWidth)

/** Keeps the fraction of an extreme value finite as a [Float]. */
private const val MAX_FRACTION: Double = 1e9

/** The smallest scale that counts as extended, for a Level barely past the bar's end value. */
private const val MIN_EXTENDED_SCALE: Float = 1.000001f
