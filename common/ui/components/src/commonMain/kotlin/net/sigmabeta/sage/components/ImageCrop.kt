package net.sigmabeta.sage.components

/**
 * The part of a picture to show, as fractions of its width and height from the top left corner.
 *
 * Allowing [EDGE_TOLERANCE] past the edges absorbs rounding error in fractions worked out from
 * pixels without letting a crop leave the picture.
 */
data class ImageCrop(
    val left: Float,
    val top: Float,
    val width: Float,
    val height: Float,
) {
    init {
        require(width > 0f && height > 0f) {
            "crop must have a size: width=$width height=$height"
        }
        require(
            left >= -EDGE_TOLERANCE &&
                top >= -EDGE_TOLERANCE &&
                left + width <= 1f + EDGE_TOLERANCE &&
                top + height <= 1f + EDGE_TOLERANCE,
        ) {
            "crop must lie within the picture: left=$left top=$top width=$width height=$height"
        }
    }

    private companion object {
        const val EDGE_TOLERANCE = 0.001f
    }
}
