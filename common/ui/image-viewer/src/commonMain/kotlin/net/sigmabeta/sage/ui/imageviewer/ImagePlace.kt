package net.sigmabeta.sage.ui.imageviewer

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size

/**
 * An image of size [image], at the scale it is drawn, on a [display]; both in pixels. Its offset is where
 * its top left corner is from the display's.
 *
 * Along an axis where the image is no larger than the display it is centred and can't move. Along one where
 * it is larger, it can move until its edge reaches the display's, and no further.
 */
internal data class ImagePlace(val image: Size, val display: Size) {
    val isWiderThanDisplay: Boolean get() = image.width > display.width + TOLERANCE_PX

    /** How far the image can move along each axis: zero or negative, down to its end. */
    val end: Offset
        get() = Offset(minOf(0f, display.width - image.width), minOf(0f, display.height - image.height))

    /** Where the image opens: centred, or at its start where it is larger than the display. */
    val opening: Offset get() = clamp(Offset.Zero)

    /** The nearest offset to [offset] that the image can have. */
    fun clamp(offset: Offset): Offset = Offset(
        x = clampAxis(offset.x, image.width, display.width),
        y = clampAxis(offset.y, image.height, display.height),
    )

    /** The offset in [to] that keeps the point now in the middle of the display there, as far as [to] allows. */
    fun zoomAroundCentre(offset: Offset, to: ImagePlace): Offset = to.clamp(
        Offset(
            x = keepCentre(offset.x, image.width, display.width, to.image.width, to.display.width),
            y = keepCentre(offset.y, image.height, display.height, to.image.height, to.display.height),
        ),
    )

    /**
     * The offset after the display, or the scale that suits it, has changed to [to]: as [zoomAroundCentre], but
     * an axis that is still where it opened stays there, so an image that hasn't been scrolled shows its top.
     */
    fun resizeTo(to: ImagePlace, offset: Offset): Offset {
        val kept = zoomAroundCentre(offset, to)
        return Offset(
            x = if (offset.x == opening.x) to.opening.x else kept.x,
            y = if (offset.y == opening.y) to.opening.y else kept.y,
        )
    }
}

private fun clampAxis(offset: Float, image: Float, display: Float): Float =
    if (image <= display) (display - image) / 2f else offset.coerceIn(display - image, 0f)

private fun keepCentre(offset: Float, image: Float, display: Float, newImage: Float, newDisplay: Float): Float {
    val fraction = if (image > 0f) (display / 2f - offset) / image else 0f
    return newDisplay / 2f - fraction * newImage
}

/** Less than this over the display's width comes from rounding a scale, and isn't worth panning for. */
internal const val TOLERANCE_PX = 0.5f
