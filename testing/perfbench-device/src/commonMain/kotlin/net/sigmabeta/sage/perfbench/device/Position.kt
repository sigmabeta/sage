package net.sigmabeta.sage.perfbench.device

/**
 * Where a scroller is: the texts and content descriptions it shows whole, with their offsets from its
 * own top-left corner, sorted. It is a position fingerprint, not a content check: two reads at the same
 * scroll offset are equal, and any offset change moves at least one entry.
 */
typealias Position = List<String>

private const val DIFF_ENTRIES = 6

/** A rectangle in screen coordinates: a label's or a scroller's visible bounds. */
data class Bounds(val left: Int, val top: Int, val right: Int, val bottom: Int)

/** One label and its visible bounds, in screen coordinates. */
data class Label(val text: String, val bounds: Bounds)

/**
 * Builds the [Position] of a scroller scrolling along [axis] whose visible bounds are [viewport].
 * Fails when [labels] is empty, since then no position could be checked.
 *
 * Only labels shown whole count. A label cut off by either end of the scroller along [axis] has its
 * visible bounds clipped to that end, so its offset says where the clip is, not where the label is.
 * A label outside [viewport] is a node composed off-screen or not yet disposed: UiAutomator reports
 * its unclipped bounds when they miss the scroller entirely. A label that [covered] — the screen
 * regions system UI windows occupy, such as the navigation bar or the status bar — overlaps with
 * positive area is not shown whole either: a user cannot see it, yet whether the accessibility tree
 * reports it flips with a sub-pixel shift of the content, so it would fail a check on a list that
 * did return. A covered region that holds the whole [viewport] is ignored: a shade or a full-screen
 * overlay would otherwise drop every label and leave nothing to compare. All of these come and go
 * as a list settles. The result is empty when no label is whole.
 *
 * A label that spans the scroller's full extent along [axis] counts as whole too: a page in a
 * portrait page strip, or a list item exactly as tall as its list, is never clear of both ends.
 * Visible bounds alone cannot tell that exact fit from a label larger than the viewport and clipped
 * at both ends (a zoomed page), so both count, deliberately. Such a label pins only that it covers
 * the scroller along the axis, which makes the fingerprint coarser but never weaker than dropping
 * it: a real shift leaves it clipped at one end, so it leaves the position and the check still
 * fails. A label that was dropped left an empty position, which skipped the check entirely.
 */
fun positionOf(
    viewport: Bounds,
    axis: ScrollerKind,
    labels: List<Label>,
    covered: List<Bounds> = emptyList(),
): Position {
    check(labels.isNotEmpty()) { "The scroller shows no text to locate it by" }
    val systemUi = covered.filterNot { it.contains(viewport) }
    return labels.filter { viewport.showsWhole(it.bounds, axis, systemUi) }
        .map { "${it.text}@${it.bounds.left - viewport.left},${it.bounds.top - viewport.top}" }
        .sorted()
}

private fun Bounds.showsWhole(label: Bounds, axis: ScrollerKind, covered: List<Bounds>): Boolean {
    val inside = label.left >= left && label.top >= top && label.right <= right && label.bottom <= bottom &&
        label.left < label.right && label.top < label.bottom
    val clearOfEnds = when (axis) {
        ScrollerKind.VERTICAL -> label.top > top && label.bottom < bottom
        ScrollerKind.HORIZONTAL -> label.left > left && label.right < right
    }
    val spansAxis = when (axis) {
        ScrollerKind.VERTICAL -> label.top == top && label.bottom == bottom
        ScrollerKind.HORIZONTAL -> label.left == left && label.right == right
    }
    return inside && (clearOfEnds || spansAxis) && covered.none { it.overlaps(label) }
}

/**
 * Whether the two rectangles share area. Touching edges do not count: a label ending where a system
 * window starts is wholly visible.
 */
private fun Bounds.overlaps(other: Bounds): Boolean =
    minOf(right, other.right) > maxOf(left, other.left) &&
        minOf(bottom, other.bottom) > maxOf(top, other.top)

/** Whether this rectangle holds all of [other], edges included. */
private fun Bounds.contains(other: Bounds): Boolean =
    left <= other.left && top <= other.top && right >= other.right && bottom >= other.bottom

/** The entries only [start] or only [now] has, for a failed position check's message. */
fun positionDiff(start: Position, now: Position, entries: Int = DIFF_ENTRIES): String =
    "only at start ${(start - now.toSet()).take(entries)}, only now ${(now - start.toSet()).take(entries)}"

/**
 * Fails unless [now] equals [start]: a pass that starts anywhere else measures a different
 * workload. [what] names the surface and [whenChecked] the moment, for the message. An empty [start]
 * showed no whole label, so there is nothing to compare and the check passes; the caller logs it.
 */
fun checkReturned(what: String, start: Position, now: Position, whenChecked: String) {
    if (start.isEmpty()) return
    check(now == start) { "$what did not return to where it started $whenChecked: ${positionDiff(start, now)}" }
}
