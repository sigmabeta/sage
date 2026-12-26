package net.sigmabeta.sage.perfbench.device

/** How long a drag holds still before lifting, so the release has no velocity and nothing flings. */
internal const val DRAG_HOLD_MS = 250L

private const val MILLIS_PER_SECOND = 1_000

/** What one touch event of a drag does. */
internal enum class TouchAction { DOWN, MOVE, UP, CANCEL }

/** One touch event of a drag, in screen pixels. */
internal data class Touch(val action: TouchAction, val x: Int, val y: Int)

/**
 * The part of a scroller a stroke may touch: [margin] px in from its edges, where the system gesture
 * zones are. A row is too short for vertical margins and only needs horizontal ones.
 */
internal fun Bounds.gestureArea(margin: Int): Bounds {
    val vertical = if (bottom - top > right - left) margin else 0
    return Bounds(left + margin, top + vertical, right - margin, bottom - vertical)
}

/**
 * The touch events of one no-fling [stroke] in [area], [stepMs] apart: a constant-speed drag at
 * [pixelsPerSecond] against the content's direction, starting on the edge the content moves toward,
 * then [DRAG_HOLD_MS] held still before the lift.
 *
 * The points, their timing and the rounding are those of UiAutomator's `UiObject2.scroll`, so results
 * stay comparable with runs that used it: positions truncate to whole pixels, and the lift is the
 * first step after the drag's full time.
 */
internal fun dragTouches(area: Bounds, stroke: Stroke, pixelsPerSecond: Int, stepMs: Long): List<Touch> {
    // Nothing to move is a tap, which would open a row; past 1 the finger leaves the area.
    require(stroke.percent > 0f && stroke.percent <= 1f) {
        "stroke percent must be above 0 and at most 1, was ${stroke.percent}"
    }
    require(pixelsPerSecond > 0) { "speed must be positive, was $pixelsPerSecond" }
    require(stepMs > 0) { "stepMs must be positive, was $stepMs" }
    val width = area.right - area.left
    val height = area.bottom - area.top
    val centerX = (area.left + area.right) shr 1
    val centerY = (area.top + area.bottom) shr 1
    val across = (width * stroke.percent).toInt()
    val along = (height * stroke.percent).toInt()
    // The finger goes the opposite way to the content.
    val (start, distance) = when (stroke.direction) {
        StrokeDirection.DOWN -> Touch(TouchAction.DOWN, centerX, area.bottom) to (0 to -along)
        StrokeDirection.UP -> Touch(TouchAction.DOWN, centerX, area.top) to (0 to along)
        StrokeDirection.RIGHT -> Touch(TouchAction.DOWN, area.right, centerY) to (-across to 0)
        StrokeDirection.LEFT -> Touch(TouchAction.DOWN, area.left, centerY) to (across to 0)
    }
    val (dx, dy) = distance
    val length = maxOf(dx, -dx, dy, -dy)
    val moveMs = (MILLIS_PER_SECOND * length.toDouble() / pixelsPerSecond).toLong()
    val moves = (stepMs..moveMs + DRAG_HOLD_MS step stepMs).map { time ->
        val fraction = if (time < moveMs) time.toFloat() / moveMs else 1f
        Touch(TouchAction.MOVE, start.x + (fraction * dx).toInt(), start.y + (fraction * dy).toInt())
    }
    return listOf(start) + moves + Touch(TouchAction.UP, start.x + dx, start.y + dy)
}

/**
 * Sends [touches] through [inject], calling [pause] between them. When one is refused or throws, the
 * pointer is cancelled before the failure leaves, so no later gesture starts with a finger still down.
 */
internal fun performDrag(touches: List<Touch>, inject: (Touch) -> Boolean, pause: () -> Unit) {
    var last = touches.first()
    try {
        touches.forEachIndexed { index, touch ->
            if (index > 0) pause()
            last = touch
            check(inject(touch)) { "The system refused touch event ${index + 1} of ${touches.size}: $touch" }
        }
    } catch (@Suppress("TooGenericExceptionCaught") failure: Throwable) {
        // A failure to cancel must not replace the one being reported.
        runCatching {
            check(inject(last.copy(action = TouchAction.CANCEL))) { "The system refused to cancel the pointer" }
        }.onFailure(failure::addSuppressed)
        throw failure
    }
}
