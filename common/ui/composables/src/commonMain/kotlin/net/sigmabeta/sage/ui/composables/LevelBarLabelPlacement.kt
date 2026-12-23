package net.sigmabeta.sage.ui.composables

/**
 * Where a Level Bar's start and end labels sit, measured from the bar's start edge.
 *
 * @property endLabelStart The end label's start, clamped inside the bar.
 * @property gap The space between the start label's end and the end label's start.
 * @property startLabelVisible Whether the start label is shown; it is hidden when [gap] is below
 *   the minimum gap, but still keeps its measured width for the calculation.
 */
internal data class LevelBarLabelPlacement(
    val endLabelStart: Float,
    val gap: Float,
    val startLabelVisible: Boolean,
)

/**
 * Places the start and end labels for a bar [barWidth] wide whose end value is drawn at [endX],
 * using the measured label widths. Coordinates run from the bar's start edge, so in
 * right-to-left layout the renderer mirrors them from the right edge.
 */
internal fun levelBarLabelPlacement(
    barWidth: Float,
    endX: Float,
    startLabelWidth: Float,
    endLabelWidth: Float,
    minGap: Float,
): LevelBarLabelPlacement {
    val endLabelStart = (endX - endLabelWidth / 2f)
        .coerceIn(0f, (barWidth - endLabelWidth).coerceAtLeast(0f))
    val gap = endLabelStart - startLabelWidth
    return LevelBarLabelPlacement(
        endLabelStart = endLabelStart,
        gap = gap,
        startLabelVisible = gap >= minGap,
    )
}
