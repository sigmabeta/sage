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
 *   and above 1 when the Level passes the end value. Its target is `0` while the Level is hidden.
 * @property crossing The Level's value as a fraction from the bar's start to its end value, not
 *   below 0 and above 1 when the Level passes the end value, also while the Level is hidden: where
 *   it starts stripes and stops tinting in higher Levels.
 * @property shown `1` when the Level is visible and `0` when it is hidden.
 * @property turn How far this Level, as a crossing, turns the stripes of the Levels that pass it.
 */
internal data class LevelBarLevelValues(
    val end: Float,
    val crossing: Float,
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
 * @property levels The Levels that draw, in declared priority order.
 * @property endFraction Where the bar's end value is on the drawn scale.
 * @property divider The divider's opacity.
 */
internal data class LevelBarFrame(
    val levels: List<LevelBarLevelGeometry>,
    val endFraction: Double,
    val divider: Float,
)

/** A [part] in whole pixels from the bar's start, with the running stripe [phase] at [startX]. */
internal data class LevelBarPartSpan(
    val part: LevelBarPartGeometry,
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
    val visible = levels.mapIndexedNotNull { position, level ->
        if (level.visible) LevelBarGeometryInput(position, level.value) else null
    }
    val geometry = levelBarGeometry(visible, start, end)
    fun fraction(value: Double): Float = ((value - start) / (end - start)).coerceIn(0.0, MAX_FRACTION).toFloat()
    return LevelBarMotionTargets(
        levels = levels.mapIndexed { position, level ->
            val turns = level.visible &&
                levelBarTurnsStripes(LevelBarGeometryInput(position, level.value), visible, start, end)
            val value = fraction(level.value)
            LevelBarLevelValues(
                end = if (level.visible) value else 0f,
                crossing = value,
                shown = if (level.visible) 1f else 0f,
                turn = if (turns) 1f else 0f,
            )
        },
        scale = if (geometry.extended) fraction(geometry.scaleEnd).coerceAtLeast(MIN_EXTENDED_SCALE) else 1f,
        geometry = geometry,
    )
}

/** The frame of a bar whose values have all reached [targets], with exact positions. */
internal fun levelBarFrame(targets: LevelBarMotionTargets): LevelBarFrame = LevelBarFrame(
    levels = targets.geometry.levels,
    endFraction = targets.geometry.endFraction,
    divider = targets.divider,
)

/**
 * The frame of a bar whose animated values are [levels], [scale] and [divider] right now.
 *
 * A Level that lies past the drawn scale, such as one growing while the scale still extends to
 * it, stops at the bar's end. A hidden Level keeps drawing while its end shrinks to the start,
 * even after it has faded out.
 */
internal fun levelBarFrame(
    levels: List<LevelBarLevelValues>,
    scale: Float,
    divider: Float,
): LevelBarFrame {
    // Fractions of the bar's end value, so the bar runs from 0 to 1 and the scale ends at or past 1.
    val drawnScale = scale.toDouble().coerceAtLeast(1.0)
    val drawn = levels.mapIndexedNotNull { position, level ->
        if (level.shown > 0f || level.end > 0f) {
            LevelBarDrawnLevel(
                position = position,
                value = level.end.toDouble(),
                crossing = level.crossing.toDouble(),
                shown = level.shown,
                turn = level.turn,
            )
        } else {
            null
        }
    }
    return LevelBarFrame(
        levels = drawn.map { levelBarLevelGeometry(it, drawn, start = 0.0, end = 1.0, scaleEnd = drawnScale) },
        endFraction = 1.0 / drawnScale,
        divider = divider,
    )
}

/**
 * The parts of [level] in whole pixels on a bar [barWidth] wide, leaving out those too narrow to
 * draw. The stripe phase starts as the distance from the bar's start and advances by the lean, so
 * stripes meet where two parts do.
 */
internal fun levelBarPartSpans(level: LevelBarLevelGeometry, barWidth: Float): List<LevelBarPartSpan> {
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
