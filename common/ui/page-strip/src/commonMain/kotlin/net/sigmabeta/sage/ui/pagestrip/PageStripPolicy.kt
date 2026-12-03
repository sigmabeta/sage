package net.sigmabeta.sage.ui.pagestrip

/** Which way a Turn goes along the strip. */
public enum class TurnDirection { FORWARD, BACKWARD }

/**
 * Where the strip sits and which Page is the Focused page.
 *
 * @property offset the zoomed strip x at the viewport's left edge; negative when a short strip is
 *   centred (see [PageStripLayout.clampOffset]).
 * @property focusedPage the 0-based Focused page.
 */
public data class StripPosition(val offset: Float, val focusedPage: Int)

/**
 * The position a Turn in [direction] lands on, starting at [offset] with [focusedPage] focused.
 * The target becomes the Focused page. When no Turn is possible the input is returned unchanged.
 */
public fun turn(
    layout: PageStripLayout,
    offset: Float,
    focusedPage: Int,
    direction: TurnDirection,
): StripPosition {
    val target = turnTarget(layout, offset, focusedPage, direction)
    val centred = layout.pageStart(target) + layout.pageWidth / 2f - layout.viewportWidth / 2f
    return StripPosition(layout.clampOffset(centred), target)
}

private fun turnTarget(
    layout: PageStripLayout,
    offset: Float,
    focusedPage: Int,
    direction: TurnDirection,
): Int {
    val step = if (direction == TurnDirection.FORWARD) 1 else -1
    if (!layout.isWide) return focusedPage + step
    var candidate = focusedPage + step
    while (candidate in 0 until layout.pageCount && layout.isFullyVisible(candidate, offset)) {
        candidate += step
    }
    return candidate
}
