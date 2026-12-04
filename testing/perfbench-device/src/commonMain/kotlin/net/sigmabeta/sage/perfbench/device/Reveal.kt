package net.sigmabeta.sage.perfbench.device

/** A reveal strokes at most this many times before it gives up on a target that never came into view. */
const val DEFAULT_REVEAL_STROKES = 5

/** Where a reveal target sits along the axis of the scroller that would bring it into view. */
enum class Placement {
    /** Shown whole, clear of both ends of the scroller: nothing to do. */
    WHOLE,

    /** Cut off by the scroller's far end, or beyond it: below the fold of a vertical list. */
    AFTER,

    /** Cut off by the scroller's near end, or before it: a stroke toward the end would only lose it. */
    BEFORE,

    /** Not on screen at all, as a row a lazy list has not composed yet. */
    ABSENT,
}

/**
 * One look at the screen for a reveal: the scroller's visible bounds, null when the screen has no
 * scroller of that kind, and the target's, null when it is not on screen.
 */
data class RevealView(val viewport: Bounds?, val target: Bounds?)

/**
 * Where [RevealView.target] sits along [axis]. A target is whole when it lies clear of both ends of
 * the scroller; a clipped one has its bounds cut to an end, so touching one counts as cut off.
 *
 * With no scroller the content already fits its screen (Compose marks a list scrollable only while it
 * can scroll), so a target that is on screen at all is shown whole.
 */
fun placementOf(view: RevealView, axis: ScrollerKind): Placement {
    val target = view.target
    val viewport = view.viewport
    return when {
        target == null -> Placement.ABSENT
        viewport == null -> Placement.WHOLE
        else -> placementAlong(viewport, target, axis)
    }
}

private fun placementAlong(viewport: Bounds, target: Bounds, axis: ScrollerKind): Placement {
    val (viewStart, viewEnd, targetStart, targetEnd) = when (axis) {
        ScrollerKind.VERTICAL -> listOf(viewport.top, viewport.bottom, target.top, target.bottom)
        ScrollerKind.HORIZONTAL -> listOf(viewport.left, viewport.right, target.left, target.right)
    }
    return when {
        targetStart > viewStart && targetEnd < viewEnd && targetStart < targetEnd -> Placement.WHOLE
        targetEnd >= viewEnd -> Placement.AFTER
        else -> Placement.BEFORE
    }
}

/** What [Reveal.undo] did. */
enum class UndoOutcome {
    /** The reveal did not move the scroller (or was already undone), so nothing was stroked. */
    NOTHING_TO_UNDO,

    /** Stroked back and checked the scroller is where the reveal found it. */
    RETURNED,

    /**
     * The scroller stopped being one (the content now fits its screen, as when a collapsing top bar
     * grows the viewport), so it was left where it is. Logged, not failed.
     */
    SCROLLER_GONE,
}

/** What a reveal needs from the device. `Gestures` supplies it on a phone; a test supplies a fake. */
internal interface RevealDriver {
    /** The scroller's and the target's visible bounds, once the screen holds still. */
    fun look(): RevealView

    /** Whether the screen has the scroller at all. */
    fun hasScroller(): Boolean

    fun stroke(stroke: Stroke)

    /** Where the scroller is once it holds still: the start the return is checked against. */
    fun settledPosition(): Position

    /** Fails unless the scroller is back at [start]. */
    fun checkReturned(start: Position)

    fun log(message: String)
}

/**
 * Strokes [axis]'s scroller toward its end until the target is shown whole, or not at all when it
 * already is. Fails when the target lies before the scroller's start, when it is off screen and there
 * is no scroller to bring it in, or when [maxStrokes] strokes of [percent] did not reveal it.
 */
internal fun reveal(
    driver: RevealDriver,
    axis: ScrollerKind,
    what: String,
    percent: Float = DEFAULT_OUT_PERCENT,
    returnPercent: Float = DEFAULT_RETURN_PERCENT,
    maxStrokes: Int = DEFAULT_REVEAL_STROKES,
): Reveal {
    require(percent in 0f..1f && returnPercent in 0f..1f) { "stroke percents must be within 0..1" }
    var placement = placementOf(driver.look(), axis)
    if (placement == Placement.WHOLE) {
        driver.log("$BENCH_LABEL reveal $what already in view, no stroke")
        return Reveal(driver, axis, what, strokes = 0, start = emptyList(), returnPercent = returnPercent)
    }
    check(driver.hasScroller()) { "$what is ${placement.name.lowercase()} and there is no scroller to reveal it" }
    val start = driver.settledPosition()
    var strokes = 0
    while (placement != Placement.WHOLE) {
        check(placement != Placement.BEFORE) {
            "$what lies before the start of the scroller after $strokes strokes; a reveal only strokes toward the end"
        }
        check(strokes < maxStrokes) { "$what was still ${placement.name.lowercase()} after $maxStrokes strokes" }
        check(strokes == 0 || driver.hasScroller()) {
            "The scroller stopped scrolling after $strokes strokes with $what still ${placement.name.lowercase()}"
        }
        driver.stroke(Stroke(axis.towardEnd, percent))
        strokes++
        placement = placementOf(driver.look(), axis)
    }
    driver.log("$BENCH_LABEL reveal $what in view after $strokes strokes")
    return Reveal(driver, axis, what, strokes, start, returnPercent)
}

/**
 * The result of a reveal: whether it [moved] the scroller, and how to [undo] that. A screen that
 * already shows the target is left alone, so a scenario's return is conditional on its reveal.
 */
class Reveal internal constructor(
    private val driver: RevealDriver,
    private val axis: ScrollerKind,
    private val what: String,
    /** How many strokes toward the end it took to show the target whole; 0 when it already was. */
    val strokes: Int,
    private val start: Position,
    private val returnPercent: Float,
) {
    private var undone = false

    val moved: Boolean get() = strokes > 0

    /**
     * Strokes back to where the reveal started, one overshooting stroke per stroke out, and checks the
     * scroller got there. Does nothing when the reveal did not move. When the scroller is gone (its
     * content now fits the screen) it logs that and leaves the screen as it is, rather than fail on a
     * list that cannot scroll.
     */
    fun undo(): UndoOutcome {
        if (!moved || undone) return UndoOutcome.NOTHING_TO_UNDO
        undone = true
        var returned = 0
        while (returned < strokes && driver.hasScroller()) {
            driver.stroke(Stroke(axis.towardEnd.opposite, returnPercent))
            returned++
        }
        return if (returned < strokes) {
            driver.log(
                "$BENCH_LABEL reveal $what: no scroller to return with after $returned of $strokes return strokes, " +
                    "left where it is",
            )
            UndoOutcome.SCROLLER_GONE
        } else {
            driver.checkReturned(start)
            UndoOutcome.RETURNED
        }
    }
}
