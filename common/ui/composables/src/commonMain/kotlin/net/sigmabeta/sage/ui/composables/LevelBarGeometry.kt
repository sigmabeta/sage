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

/** The direction a striped part's stripes lean in left-to-right coordinates. */
internal enum class LevelBarStripeDirection {
    /** Leans like `/`: the running phase advances with `x`. */
    Forward,

    /** Leans like `\`: the running phase retreats with `x`. */
    Backward,
}

/**
 * One part of a Level between its start, its crossings and its end.
 *
 * @property startFraction Where the part starts on the scaled bar.
 * @property endFraction Where the part ends on the scaled bar.
 * @property stripeDirection How the part's stripes lean, or `null` when the part is solid.
 * @property tintPosition The declared position of the visible lower-priority Level that supplies
 *   the tint between this striped part's stripes, or `null` when the empty colour shows.
 */
internal data class LevelBarPartGeometry(
    val startFraction: Double,
    val endFraction: Double,
    val stripeDirection: LevelBarStripeDirection?,
    val tintPosition: Int?,
)

/**
 * Where one visible Level starts, crosses and ends on the bar.
 *
 * @property position The Level's declared position in the row.
 * @property endFraction The Level's end as a fraction of the scaled bar, clamped to `0..1`: a
 *   value at or below the start ends at `0`, and the largest visible Level ends at `1`.
 * @property crossings Distinct crossing fractions in ascending order: the visible lower-priority
 *   Level values this Level passes (one below the start counts as the start), and the bar's end
 *   value when this Level passes it.
 * @property parts The Level's solid and striped parts in ascending order; empty when the Level
 *   draws nothing.
 */
internal data class LevelBarLevelGeometry(
    val position: Int,
    val endFraction: Double,
    val crossings: List<Double>,
    val parts: List<LevelBarPartGeometry>,
) {
    /** Whether the Level draws anything on the bar. */
    val draws: Boolean get() = endFraction > 0.0
}

/**
 * Works out the geometry of the bar for [visibleLevels] against [start] and [end].
 *
 * Only visible Levels are passed in; hidden Levels are the caller's concern.
 */
internal fun levelBarGeometry(
    visibleLevels: List<LevelBarGeometryInput>,
    start: Double,
    end: Double,
): LevelBarGeometry {
    val scaleEnd = maxOf(end, visibleLevels.maxOfOrNull { it.value } ?: end)
    val span = scaleEnd - start
    return LevelBarGeometry(
        levels = visibleLevels.map { level -> levelGeometry(visibleLevels, level, start, end, span) },
        scaleEnd = scaleEnd,
        endFraction = ((end - start) / span).coerceIn(0.0, 1.0),
        extended = scaleEnd > end,
    )
}

private fun levelGeometry(
    visibleLevels: List<LevelBarGeometryInput>,
    level: LevelBarGeometryInput,
    start: Double,
    end: Double,
    span: Double,
): LevelBarLevelGeometry {
    if (level.value <= start) {
        return LevelBarLevelGeometry(level.position, 0.0, emptyList(), emptyList())
    }
    fun fraction(value: Double): Double = ((value - start) / span).coerceIn(0.0, 1.0)
    fun normalizedZero(value: Double): Double = if (value == 0.0) 0.0 else value

    val lowerLevels = visibleLevels.filter { it.position > level.position }
    val crossingValues = buildList {
        lowerLevels.forEach { lower ->
            if (lower.value < level.value) add(normalizedZero(maxOf(lower.value, start)))
        }
        if (level.value > end) add(normalizedZero(end))
    }.distinct().sorted()

    val parts = buildList {
        val firstCrossing = crossingValues.firstOrNull()
        if (firstCrossing == null) {
            add(LevelBarPartGeometry(0.0, fraction(level.value), stripeDirection = null, tintPosition = null))
        } else {
            if (firstCrossing > start) {
                add(
                    LevelBarPartGeometry(
                        startFraction = 0.0,
                        endFraction = fraction(firstCrossing),
                        stripeDirection = null,
                        tintPosition = null,
                    ),
                )
            }
            crossingValues.forEachIndexed { index, partStart ->
                val partEnd = crossingValues.getOrNull(index + 1) ?: level.value
                val direction = if (index % 2 == 0) {
                    LevelBarStripeDirection.Forward
                } else {
                    LevelBarStripeDirection.Backward
                }
                val tintPosition = lowerLevels
                    .filter { it.value >= partEnd }
                    .minByOrNull { it.position }
                    ?.position
                add(
                    LevelBarPartGeometry(
                        startFraction = fraction(partStart),
                        endFraction = fraction(partEnd),
                        stripeDirection = direction,
                        tintPosition = tintPosition,
                    ),
                )
            }
        }
    }
    return LevelBarLevelGeometry(
        position = level.position,
        endFraction = fraction(level.value),
        crossings = crossingValues.map(::fraction),
        parts = parts,
    )
}
