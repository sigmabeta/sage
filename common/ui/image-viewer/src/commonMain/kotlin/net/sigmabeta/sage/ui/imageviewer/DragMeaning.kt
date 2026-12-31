package net.sigmabeta.sage.ui.imageviewer

import androidx.compose.ui.geometry.Offset
import kotlin.math.abs

/** What a drag does, from the moment it passes the touch slop until the finger lifts. */
internal enum class DragMeaning {
    /** Moves to the next or previous image. */
    MOVE,

    /** Pans or scrolls the image within its bounds. */
    PAN,
}

/**
 * What a drag that has gone by [dragged] when it passes the touch slop means, for an image at [offset].
 *
 * An upright drag pans. A sideways one moves to the neighbour it pulls in when the image fits the display's
 * width, or was already at that side's edge; otherwise it pans. A pan that reaches the edge stops there, so
 * it takes a new drag to move on.
 */
internal fun dragMeaning(place: ImagePlace, offset: Offset, dragged: Offset): DragMeaning {
    val isSideways = abs(dragged.x) > abs(dragged.y)
    val isAtEdge = if (dragged.x < 0f) offset.x <= place.end.x + TOLERANCE_PX else offset.x >= -TOLERANCE_PX
    return if (isSideways && (!place.isWiderThanDisplay || isAtEdge)) DragMeaning.MOVE else DragMeaning.PAN
}

/**
 * How far a moving drag that began by [draggedX] can take the image: up to one display's width either way, but
 * only towards the side it began on for an image wider than the display, whose other edge is out of sight.
 */
internal fun moveRange(place: ImagePlace, draggedX: Float): ClosedFloatingPointRange<Float> {
    val width = place.display.width
    return when {
        !place.isWiderThanDisplay -> -width..width
        draggedX < 0f -> -width..0f
        else -> 0f..width
    }
}

/**
 * How many images to move on when a moving drag is released: 1 for the next, -1 for the previous, 0 to spring
 * back. It moves on past half the display's [width], or when released faster than [flingVelocity]; a release
 * as fast the other way returns, however far the drag went.
 *
 * @param dragged how far the image was dragged; negative pulls in the next one.
 * @param velocity the finger's speed at release, with the same sign as [dragged].
 */
internal fun stepAfterDrag(dragged: Float, width: Float, velocity: Float, flingVelocity: Float): Int {
    val isForward = dragged < 0f
    val velocityOnwards = if (isForward) -velocity else velocity
    val movesOn = velocityOnwards > flingVelocity ||
        (abs(dragged) > width / 2f && velocityOnwards >= -flingVelocity)
    return when {
        dragged == 0f || !movesOn -> 0
        isForward -> 1
        else -> -1
    }
}
