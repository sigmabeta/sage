package net.sigmabeta.sage.perfbench.device

/**
 * Which way a stroke moves the *content* (what `UiObject2.scroll` calls its direction): [DOWN] moves
 * toward the end of a vertical list, [RIGHT] toward the end of a horizontal one. Not where the
 * finger goes: `swipe` names that, and mixing them up is a silent no-op at the top.
 */
enum class StrokeDirection {
    UP,
    DOWN,
    LEFT,
    RIGHT,
    ;

    val opposite: StrokeDirection
        get() = when (this) {
            UP -> DOWN
            DOWN -> UP
            LEFT -> RIGHT
            RIGHT -> LEFT
        }
}

/** Which of a screen's scrollers a stroke targets. */
enum class ScrollerKind {
    VERTICAL,
    HORIZONTAL,
    ;

    /** The direction that moves this scroller's content toward its end. */
    val towardEnd: StrokeDirection
        get() = when (this) {
            VERTICAL -> StrokeDirection.DOWN
            HORIZONTAL -> StrokeDirection.RIGHT
        }
}

/** One no-fling stroke: move [percent] of the scroller's extent toward [direction]. */
data class Stroke(val direction: StrokeDirection, val percent: Float)

/** Each stroke toward the end moves this share of the scroller's extent. */
const val DEFAULT_OUT_PERCENT = 0.6f

/**
 * The stroke back is longer than the stroke out, so it stops against the list's start edge: the same
 * place every cycle. Equal strokes are not quite symmetric (a row came back 4 px short on one
 * phone), and a shortfall that varies would make the workload vary.
 */
const val DEFAULT_RETURN_PERCENT = 0.8f

/**
 * One cycle of a fixed workload: [pages] strokes toward [direction], then enough strokes back to
 * stop against the start edge. Each outward stroke is [outPercent]; the way back is a single
 * overshooting stroke of [returnPercent] per page, so a pager that moved [pages] pages is returned
 * in as many strokes. The plan is the same on every pass.
 */
fun outAndBack(
    direction: StrokeDirection,
    pages: Int = 1,
    outPercent: Float = DEFAULT_OUT_PERCENT,
    returnPercent: Float = DEFAULT_RETURN_PERCENT,
): List<Stroke> {
    require(pages > 0) { "pages must be positive, was $pages" }
    require(outPercent in 0f..1f && returnPercent in 0f..1f) { "stroke percents must be within 0..1" }
    return List(pages) { Stroke(direction, outPercent) } + List(pages) { Stroke(direction.opposite, returnPercent) }
}
