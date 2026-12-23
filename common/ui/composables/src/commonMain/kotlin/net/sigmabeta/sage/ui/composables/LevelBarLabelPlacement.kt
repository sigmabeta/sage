package net.sigmabeta.sage.ui.composables

/**
 * Where a Level Bar's start and end labels sit, measured from the bar's start edge.
 *
 * @property endLabelStart The end label's start, clamped inside the bar.
 * @property gap The space between the start label's end and the end label's start.
 * @property startLabelFits Whether [gap] is at least the minimum gap. It decides whether the start
 *   label shows when the row first appears; from then on [levelBarStartLabelShown] does.
 */
internal data class LevelBarLabelPlacement(
    val endLabelStart: Float,
    val gap: Float,
    val startLabelFits: Boolean,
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
        startLabelFits = gap >= minGap,
    )
}

/**
 * The drawn position of the end value on the bar, from the bar's start edge. Not extended, it is
 * the bar's far edge; extended, it is the rounded divider centre, kept at least [minInset] inside
 * each edge.
 */
internal fun levelBarEndX(
    barWidth: Float,
    endFraction: Double,
    extended: Boolean,
    minInset: Float,
): Float = if (!extended) {
    barWidth
} else {
    kotlin.math.round(endFraction * barWidth.toDouble())
        .toFloat()
        .coerceIn(minInset, (barWidth - minInset).coerceAtLeast(minInset))
}

/**
 * Whether the start label should be shown at this [gap], given whether it is [shown] now. It hides
 * when the gap falls below [hideBelow] and returns once the gap reaches [showFrom], so a gap that
 * hovers between the two does not make it flicker. The labels always fit on a scale that is not
 * [extended].
 */
internal fun levelBarStartLabelShown(
    shown: Boolean,
    gap: Float,
    hideBelow: Float,
    showFrom: Float,
    extended: Boolean,
): Boolean = when {
    !extended -> true
    gap < hideBelow -> false
    gap >= showFrom -> true
    else -> shown
}

/**
 * The start label's opacity while its [fade] runs: never more than the [gap] allows, so the end
 * label does not reach it before it has gone.
 */
internal fun levelBarStartLabelOpacity(fade: Float, gap: Float, hideBelow: Float): Float =
    if (hideBelow > 0f) minOf(fade, (gap / hideBelow).coerceIn(0f, 1f)) else fade
