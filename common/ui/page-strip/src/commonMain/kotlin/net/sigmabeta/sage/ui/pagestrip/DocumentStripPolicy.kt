package net.sigmabeta.sage.ui.pagestrip

import kotlin.math.abs

/**
 * The offsets the strip may pan between with [focused] as the Focused page. Every clamp of a pan,
 * a resize or a Turn asks this one function.
 *
 * - Zoomed in ([isZoomedIn]) in a viewport that is narrow for [focused]'s document
 *   ([DocumentStripLayout.isWide] false, as in portrait): that document's span alone,
 *   [DocumentStripLayout.offsetBoundsWithin], so a zoomed pan never strays into the next Sheet.
 * - Otherwise (wide, or unzoomed): the whole strip, [DocumentStripLayout.offsetBounds].
 */
fun panBounds(layout: DocumentStripLayout, focused: PagePosition): ClosedFloatingPointRange<Float> {
    val document = focused.document.coerceIn(layout.documents.indices)
    return if (!layout.isWide(document) && isZoomedIn(layout.zoom)) {
        layout.offsetBoundsWithin(document)
    } else {
        layout.offsetBounds()
    }
}

/**
 * The position a Turn in [direction] lands on, starting at [offset] with [focused] focused. It works
 * on global Pages, so a forward Turn on a document's last Page lands on the next document's first
 * Page, and a backward Turn on a first Page lands on the previous document's last Page.
 *
 * - Target: when the viewport is narrow for [focused]'s document ([DocumentStripLayout.isWide]
 *   false), it is the Page next to [focused], even from a part-scrolled position. When wide, it is
 *   the first Page past [focused] in [direction] that isn't fully visible at [offset], gaps counted,
 *   so a Turn always moves something.
 * - Placement: with an odd number of the target's document's Pages fitting fully
 *   ([DocumentStripLayout.fullyVisibleCount]), the target is centred. With an even number, the
 *   target's edge on the side the Turn came from is centred: its left edge going forward, its right
 *   edge going backward. Across a gap that keeps the target whole. The offset is then clamped with
 *   [panBounds] for the target.
 * - The target becomes the Focused page.
 *
 * When there is no target inside the strip, the input is returned unchanged. Turning while zoomed
 * is left to the caller; the arithmetic still runs in zoomed coordinates.
 */
fun turn(
    layout: DocumentStripLayout,
    offset: Float,
    focused: PagePosition,
    direction: TurnDirection,
): DocumentStripPosition {
    val target = turnTarget(layout, offset, focused, direction)
    if (target !in 0 until layout.pageCount) return DocumentStripPosition(offset, focused)
    val position = layout.positionOf(target)
    val placed = placementOffset(layout, target, direction).coerceIn(panBounds(layout, position))
    return DocumentStripPosition(placed, position)
}

/**
 * True exactly when a [turn] in [direction] would change the offset or the Focused page. False at
 * either end of the strip, for a strip of one one-Page document and for a strip that fits entirely.
 */
fun canTurn(
    layout: DocumentStripLayout,
    offset: Float,
    focused: PagePosition,
    direction: TurnDirection,
): Boolean {
    val result = turn(layout, offset, focused, direction)
    return result.focused != focused || abs(result.offset - offset) > DocumentStripLayout.EPSILON
}

/**
 * The position for opening the strip at [position], and for the Focused page after a resize that
 * changes how many Pages fit (see [resize]).
 *
 * [position] is placed as a forward Turn would place it: centred, or with an even number of Pages
 * fitting fully, with its left edge centred. The offset is then clamped with [panBounds]. A document
 * outside the strip is clamped to the nearest document, then a Page outside that document to its
 * nearest Page, and the result becomes the Focused page.
 */
fun placePage(layout: DocumentStripLayout, position: PagePosition): DocumentStripPosition {
    val document = position.document.coerceIn(layout.documents.indices)
    val target = PagePosition(document, position.page.coerceIn(0, layout.documents[document].pageCount - 1))
    val offset = placementOffset(layout, layout.globalIndex(target), TurnDirection.FORWARD)
    return DocumentStripPosition(offset.coerceIn(panBounds(layout, target)), target)
}

/**
 * Where the strip sits after the viewport resizes from [old] to [new], when it sat at [oldOffset]
 * with [focused] focused. Applied to each frame of an animated resize, it moves the strip
 * continuously. [focused] must be a Page of both layouts.
 *
 * - When the viewport's width changes and with it [focused]'s document's
 *   [DocumentStripLayout.fullyVisibleCount] (a rotation, a big window resize), and the strip isn't
 *   zoomed, [focused] is placed as [placePage] says. A height-only change never does this.
 * - Otherwise the strip point under the viewport's centre stays under it: the same fraction of the
 *   same document (or of the same gap), so it survives a change in Page width and a gap that keeps
 *   its size. Then, if [focused] was fully visible at [oldOffset], the strip isn't zoomed and the
 *   Page still fits in the viewport, the strip shifts by the least amount that keeps it fully
 *   visible. A Focused page that was only partly visible isn't pulled back, which would jump.
 * - The offset is then clamped with [panBounds].
 *
 * The Focused page never changes.
 */
fun resize(
    old: DocumentStripLayout,
    oldOffset: Float,
    new: DocumentStripLayout,
    focused: PagePosition,
): DocumentStripPosition {
    val isPlacedAgain = !isZoomedIn(new.zoom) && changesFit(old, new, focused.document)
    return if (isPlacedAgain) placePage(new, focused) else keepPlace(old, oldOffset, new, focused)
}

/**
 * As [resize], for a strip whose size may be animated, each frame from the same [old]. How many Pages fit can
 * then change half-way, and placing [focused] afresh there would jump. So it is placed as [placePage] says
 * only when the viewport also went from narrow to wide or back ([DocumentStripLayout.isWide]), as in a rotation.
 */
internal fun placeAfterResize(
    old: DocumentStripLayout,
    oldOffset: Float,
    new: DocumentStripLayout,
    focused: PagePosition,
): DocumentStripPosition {
    val isTurned = old.isWide(focused.document) != new.isWide(focused.document)
    return if (isTurned) resize(old, oldOffset, new, focused) else keepPlace(old, oldOffset, new, focused)
}

/** True when the viewport's width changes and with it how many of [document]'s Pages fit. */
private fun changesFit(old: DocumentStripLayout, new: DocumentStripLayout, document: Int): Boolean =
    abs(old.viewportWidth - new.viewportWidth) > DocumentStripLayout.EPSILON &&
        old.fullyVisibleCount(document) != new.fullyVisibleCount(document)

/** The part of [resize] that doesn't place the Page afresh. */
private fun keepPlace(
    old: DocumentStripLayout,
    oldOffset: Float,
    new: DocumentStripLayout,
    focused: PagePosition,
): DocumentStripPosition {
    val anchor = old.anchorAt(oldOffset + old.viewportWidth / 2f)
    var offset = new.pointOf(anchor) - new.viewportWidth / 2f
    val page = new.globalIndex(focused)
    val keepWhole = !isZoomedIn(new.zoom) && new.pageWidth(page) <= new.viewportWidth + DocumentStripLayout.EPSILON &&
        old.isFullyVisible(old.globalIndex(focused), oldOffset)
    if (keepWhole) {
        val start = new.pageStart(page)
        val end = start + new.pageWidth(page)
        offset = when {
            start < offset -> start
            end > offset + new.viewportWidth -> end - new.viewportWidth
            else -> offset
        }
    }
    return DocumentStripPosition(offset.coerceIn(panBounds(new, focused)), focused)
}

/**
 * Where a paging drag settles: the strip was dragged from [focused]'s place ([placePage]) to
 * [offset] and released moving at [velocity].
 *
 * - It Turns forward (see [turn]) when the drag passed half of [focused]'s width forward, or
 *   [velocity] is over [flingVelocity] forward; backward likewise. A release fast enough the other
 *   way overrides the distance.
 * - Otherwise, or past either end of the strip, it returns to [focused]'s place.
 *
 * So one drag moves at most one Page from the Focused page; crossing into the next or previous
 * document is that one Page.
 *
 * @param velocity the strip's speed at release, in strip pixels per second; positive moves towards
 *   later Pages (the finger moving left).
 * @param flingVelocity the speed, in the same units, past which a release Turns whatever the distance.
 */
fun pageAfterDrag(
    layout: DocumentStripLayout,
    offset: Float,
    focused: PagePosition,
    velocity: Float,
    flingVelocity: Float,
): DocumentStripPosition {
    val home = placePage(layout, focused)
    val dragged = offset - home.offset
    val half = layout.pageWidth(layout.globalIndex(home.focused)) / 2f
    val direction = when {
        velocity > flingVelocity || (dragged > half && velocity >= -flingVelocity) -> TurnDirection.FORWARD
        velocity < -flingVelocity || (dragged < -half && velocity <= flingVelocity) -> TurnDirection.BACKWARD
        else -> null
    }
    return direction?.let { turn(layout, home.offset, home.focused, it) } ?: home
}

/**
 * The Focused page after the strip scrolls from [previousOffset] to [newOffset].
 *
 * Zoomed in ([isZoomedIn]), it is the Page under the centre of the viewport, whatever was focused
 * before. Otherwise it is the Page that most recently became fully visible, gaps counted: of the
 * Pages fully visible at [newOffset] but not at [previousOffset], the one furthest in the scroll
 * direction. When no Page became fully visible, [focused] is kept.
 *
 * The offsets are taken as given; a caller clamps a pan with [panBounds] before asking.
 */
fun focusAfterScroll(
    layout: DocumentStripLayout,
    previousOffset: Float,
    newOffset: Float,
    focused: PagePosition,
): PagePosition {
    if (isZoomedIn(layout.zoom)) return layout.positionOf(layout.pageUnderViewportCentre(newOffset))
    // Only a Page fully visible at newOffset can be revealed: those around the new viewport.
    val first = layout.pageUnderViewportCentre(newOffset - layout.viewportWidth / 2f) - 1
    val last = layout.pageUnderViewportCentre(newOffset + layout.viewportWidth / 2f) + 1
    val revealed = (first.coerceAtLeast(0)..last.coerceAtMost(layout.pageCount - 1)).filter { page ->
        layout.isFullyVisible(page, newOffset) && !layout.isFullyVisible(page, previousOffset)
    }
    return when {
        revealed.isEmpty() -> focused
        newOffset > previousOffset -> layout.positionOf(revealed.last())
        else -> layout.positionOf(revealed.first())
    }
}

/**
 * The unclamped offset that places global Page [target] after a Turn in [direction]: with an even
 * number of its document's Pages fitting fully, [target]'s edge on the side the Turn came from is
 * centred; otherwise [target] itself is centred.
 */
private fun placementOffset(layout: DocumentStripLayout, target: Int, direction: TurnDirection): Float {
    val centreX = if (layout.fullyVisibleCount(layout.documentOf(target)).isEvenAndPositive()) {
        when (direction) {
            TurnDirection.FORWARD -> layout.pageStart(target)
            TurnDirection.BACKWARD -> layout.pageEnd(target)
        }
    } else {
        layout.pageStart(target) + layout.pageWidth(target) / 2f
    }
    return centreX - layout.viewportWidth / 2f
}

private fun Int.isEvenAndPositive() = this > 0 && this % 2 == 0

/** The global Page a Turn aims at; outside `0 until pageCount` when there is none. */
private fun turnTarget(
    layout: DocumentStripLayout,
    offset: Float,
    focused: PagePosition,
    direction: TurnDirection,
): Int {
    val step = if (direction == TurnDirection.FORWARD) 1 else -1
    val from = layout.firstPageOf(focused.document) + focused.page
    if (!layout.isWide(focused.document.coerceIn(layout.documents.indices))) return from + step
    var candidate = from + step
    while (candidate in 0 until layout.pageCount && layout.isFullyVisible(candidate, offset)) {
        candidate += step
    }
    return candidate
}
