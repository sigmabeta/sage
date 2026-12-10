package net.sigmabeta.sage.ui.pagestrip

import kotlin.math.abs

/** Which way a Turn goes along the strip. */
enum class TurnDirection { FORWARD, BACKWARD }

/**
 * Where the strip sits and which Page is the Focused page.
 *
 * @property offset the zoomed strip x at the viewport's left edge; negative when a short strip is
 *   centred (see [PageStripLayout.clampOffset]).
 * @property focusedPage the 0-based Focused page.
 */
data class StripPosition(val offset: Float, val focusedPage: Int)

/**
 * The position a Turn in [direction] lands on, starting at [offset] with [focusedPage] focused.
 *
 * - Target: in a narrow viewport ([PageStripLayout.isWide] false) it is the Page next to
 *   [focusedPage], even from a part-scrolled position. In a wide one it is the first Page past
 *   [focusedPage] in [direction] that isn't fully visible at [offset], so a Turn always moves
 *   something.
 * - Placement: with an odd number of Pages fitting fully ([PageStripLayout.fullyVisibleCount]),
 *   the target is centred. With an even number, the edge between the target and its neighbour on
 *   the side the Turn came from is centred: the target's left edge going forward, its right edge
 *   going backward. The offset is then clamped with [PageStripLayout.clampOffset].
 * - The target becomes the Focused page.
 *
 * When there is no target inside the Sheet, the input is returned unchanged. Turning while zoomed
 * is left to the caller; the arithmetic still runs in zoomed coordinates.
 */
fun turn(
    layout: PageStripLayout,
    offset: Float,
    focusedPage: Int,
    direction: TurnDirection,
): StripPosition {
    val target = turnTarget(layout, offset, focusedPage, direction)
    if (target !in 0 until layout.pageCount) return StripPosition(offset, focusedPage)
    return StripPosition(layout.clampOffset(placementOffset(layout, target, direction)), target)
}

/**
 * The position for opening the Sheet at [page], and for the Focused page after a resize that changes
 * how many Pages fit (see [resize]).
 *
 * [page] is placed as a forward Turn would place it: centred, or with an even number of Pages
 * fitting fully, with its left edge (the one it shares with the previous Page) centred. The
 * offset is then clamped. A [page] outside the Sheet is clamped to the nearest Page, and it
 * becomes the Focused page.
 */
fun placePage(layout: PageStripLayout, page: Int): StripPosition {
    val target = page.coerceIn(0, layout.pageCount - 1)
    val offset = placementOffset(layout, target, TurnDirection.FORWARD)
    return StripPosition(layout.clampOffset(offset), target)
}

/**
 * Where the strip sits after the viewport resizes from [old] to [new], when it sat at [oldOffset]
 * with [focusedPage] focused. Applied to each frame of an animated resize, it moves the strip
 * continuously.
 *
 * - When the viewport's width changes and with it [PageStripLayout.fullyVisibleCount] (a rotation,
 *   a big window resize), and the strip isn't zoomed, [focusedPage] is placed as [placePage] says.
 *   A height-only change never does this, even when it changes how many Pages fit: an app's chrome
 *   animating would otherwise snap the strip in one frame.
 * - Otherwise the strip point under the viewport's centre stays under it: the same fraction of the
 *   strip, so it survives a change in Page width. Then, if [focusedPage] was fully visible at
 *   [oldOffset], the strip isn't zoomed and the Page still fits in the viewport, the strip shifts by
 *   the least amount that keeps it fully visible. A Focused page that was only partly visible (after
 *   part of a swipe) isn't pulled back, which would jump.
 * - The offset is then clamped with [PageStripLayout.clampOffset].
 *
 * The Focused page never changes.
 */
fun resize(
    old: PageStripLayout,
    oldOffset: Float,
    new: PageStripLayout,
    focusedPage: Int,
): StripPosition {
    val zoomed = isZoomedIn(new.zoom)
    val widthChanged = abs(old.viewportWidth - new.viewportWidth) > PageStripLayout.EPSILON
    if (!zoomed && widthChanged && old.fullyVisibleCount != new.fullyVisibleCount) {
        return placePage(new, focusedPage)
    }
    val centreFraction = (oldOffset + old.viewportWidth / 2f) / old.stripWidth
    var offset = centreFraction * new.stripWidth - new.viewportWidth / 2f
    val keepWhole = !zoomed && new.pageWidth <= new.viewportWidth + PageStripLayout.EPSILON &&
        old.isFullyVisible(focusedPage, oldOffset)
    if (keepWhole) {
        val start = new.pageStart(focusedPage)
        val end = start + new.pageWidth
        offset = when {
            start < offset -> start
            end > offset + new.viewportWidth -> end - new.viewportWidth
            else -> offset
        }
    }
    return StripPosition(new.clampOffset(offset), focusedPage)
}

/**
 * Where a paging drag settles: the strip was dragged from [focusedPage]'s place ([placePage]) to
 * [offset] and released moving at [velocity].
 *
 * - It Turns forward (see [turn]) when the drag passed half a Page forward, or [velocity] is over
 *   [flingVelocity] forward; backward likewise. A release fast enough the other way overrides the
 *   distance, so a drag past half a Page flicked back returns.
 * - Otherwise, or past either end of the Sheet, it returns to [focusedPage]'s place.
 *
 * So one drag moves at most one Page from the Focused page.
 *
 * @param velocity the strip's speed at release, in strip pixels per second; positive moves towards
 *   later Pages (the finger moving left).
 * @param flingVelocity the speed, in the same units, past which a release Turns whatever the distance.
 */
fun pageAfterDrag(
    layout: PageStripLayout,
    offset: Float,
    focusedPage: Int,
    velocity: Float,
    flingVelocity: Float,
): StripPosition {
    val home = placePage(layout, focusedPage)
    val dragged = offset - home.offset
    val half = layout.pageWidth / 2f
    val direction = when {
        velocity > flingVelocity || (dragged > half && velocity >= -flingVelocity) -> TurnDirection.FORWARD
        velocity < -flingVelocity || (dragged < -half && velocity <= flingVelocity) -> TurnDirection.BACKWARD
        else -> null
    }
    return direction?.let { turn(layout, home.offset, home.focusedPage, it) } ?: home
}

/**
 * The Focused page after the strip scrolls from [previousOffset] to [newOffset].
 *
 * Zoomed in ([PageStripLayout.zoom] more than 1% past 1, see [isZoomedIn]), it is the Page under the
 * centre of the viewport, whatever was focused before. Otherwise it is the Page that most recently
 * became fully visible:
 * of the Pages fully visible at [newOffset] but not at [previousOffset], the one furthest in the
 * scroll direction. When no Page became fully visible, [focusedPage] is kept.
 */
fun focusAfterScroll(
    layout: PageStripLayout,
    previousOffset: Float,
    newOffset: Float,
    focusedPage: Int,
): Int {
    if (isZoomedIn(layout.zoom)) return layout.pageUnderViewportCentre(newOffset)
    val revealed = (0 until layout.pageCount).filter { page ->
        layout.isFullyVisible(page, newOffset) && !layout.isFullyVisible(page, previousOffset)
    }
    return when {
        revealed.isEmpty() -> focusedPage
        newOffset > previousOffset -> revealed.last()
        else -> revealed.first()
    }
}

/**
 * True when [zoom] is more than 1% past the fitted size. Every "zoomed" decision uses this, so the
 * focus rule and [PageStripState.isZoomed] agree.
 */
internal fun isZoomedIn(zoom: Float): Boolean = zoom > 1f + ZOOMED_TOLERANCE

/** How far past the fitted size counts as zoomed. */
private const val ZOOMED_TOLERANCE = 0.01f

/**
 * True exactly when a [turn] in [direction] would change the offset or the Focused page. False at
 * either end of the Sheet, for a one-Page Sheet and for a strip that fits entirely.
 */
fun canTurn(
    layout: PageStripLayout,
    offset: Float,
    focusedPage: Int,
    direction: TurnDirection,
): Boolean {
    val result = turn(layout, offset, focusedPage, direction)
    return result.focusedPage != focusedPage || abs(result.offset - offset) > PageStripLayout.EPSILON
}

/**
 * The unclamped offset that places [target] after a Turn in [direction]: with an even number of
 * Pages fitting fully, the edge [target] shares with the Page the Turn came from is centred;
 * otherwise [target] itself is centred.
 */
private fun placementOffset(layout: PageStripLayout, target: Int, direction: TurnDirection): Float {
    val centreX = if (layout.fullyVisibleCount.isEvenAndPositive()) {
        when (direction) {
            TurnDirection.FORWARD -> layout.pageStart(target)
            TurnDirection.BACKWARD -> layout.pageStart(target + 1)
        }
    } else {
        layout.pageStart(target) + layout.pageWidth / 2f
    }
    return centreX - layout.viewportWidth / 2f
}

private fun Int.isEvenAndPositive() = this > 0 && this % 2 == 0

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
