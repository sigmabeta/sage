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
 * `1` at the end.
 *
 * @property levels One entry per visible Level, in declared priority order.
 */
internal data class LevelBarGeometry(
    val levels: List<LevelBarLevelGeometry>,
)

/**
 * Where one visible Level starts and ends on the bar.
 *
 * @property position The Level's declared position in the row.
 * @property endFraction The Level's end as a fraction of the bar, clamped to `0..1`: a value at or
 *   below the start ends at `0`, and a value past the end stops at `1`.
 */
internal data class LevelBarLevelGeometry(
    val position: Int,
    val endFraction: Double,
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
    val span = end - start
    return LevelBarGeometry(
        levels = visibleLevels.map { level ->
            val fraction = (level.value - start) / span
            LevelBarLevelGeometry(
                position = level.position,
                endFraction = fraction.coerceIn(0.0, 1.0),
            )
        },
    )
}
