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
    val step = if (direction == TurnDirection.FORWARD) 1 else -1
    val target = focusedPage + step
    val placed = layout.clampOffset(layout.pageStart(target))
    return StripPosition(placed, target)
}
