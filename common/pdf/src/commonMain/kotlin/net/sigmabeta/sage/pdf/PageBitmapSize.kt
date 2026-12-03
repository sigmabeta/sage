package net.sigmabeta.sage.pdf

import kotlin.math.roundToInt

/** The pixel size to render one PDF page at, and the factor applied to its point size to get there. */
data class PageBitmapSize(
    val width: Int,
    val height: Int,
    val scalingFactor: Float,
)

/**
 * Fits a [docWidth] x [docHeight] page to [maxWidth] x [maxHeight], then scales by [zoom]. A page
 * narrower than the bounds keeps its own width (or height), so the bitmap has no empty margin; a page
 * zoomed past both bounds is clamped to them.
 */
fun computePageBitmapSize(
    maxWidth: Int,
    maxHeight: Int,
    docWidth: Int,
    docHeight: Int,
    zoom: Float,
): PageBitmapSize {
    val fitFactor = if (maxWidth < maxHeight) {
        maxWidth / docWidth.toFloat()
    } else {
        maxHeight / docHeight.toFloat()
    }
    val scalingFactor = fitFactor * zoom

    val zoomedWidth = (docWidth * scalingFactor).roundToInt()
    val zoomedHeight = (docHeight * scalingFactor).roundToInt()

    val byWidth = fillsWidth(maxWidth, maxHeight, zoomedWidth, zoomedHeight)
    val byHeight = fillsHeight(maxWidth, maxHeight, zoomedWidth, zoomedHeight)

    return PageBitmapSize(
        width = if (byHeight && !byWidth) zoomedWidth else maxWidth,
        height = if (byWidth && !byHeight) zoomedHeight else maxHeight,
        scalingFactor = scalingFactor,
    )
}

/** The bitmap spans the full width and follows the page's height. */
@Suppress("ReturnCount")
private fun fillsWidth(maxWidth: Int, maxHeight: Int, width: Int, height: Int): Boolean {
    if (maxWidth == maxHeight) return height <= width
    if (width > maxWidth) return height <= maxHeight
    if (height > maxHeight) return false
    return maxHeight > maxWidth
}

/** The bitmap spans the full height and follows the page's width. */
@Suppress("ReturnCount")
private fun fillsHeight(maxWidth: Int, maxHeight: Int, width: Int, height: Int): Boolean {
    if (maxWidth == maxHeight) return height > width
    if (width > maxWidth) return false
    if (height > maxHeight) return true
    return maxHeight <= maxWidth
}
