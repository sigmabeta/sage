package net.sigmabeta.sage.ui.imageviewer

import kotlin.math.roundToInt

/**
 * A full-width part of an image, [height] pixel rows from row [top]. A browser's largest texture can be
 * smaller than a long image, so the viewer draws each image as bands that always fit in one.
 */
internal data class ImageBand(val top: Int, val height: Int) {
    /**
     * The rows of the display this band covers when its image, [imageHeight] rows high, is drawn from row
     * [drawnTop] over [drawnHeight] rows. Whole rows, so that neighbouring bands meet without a seam.
     */
    fun placeIn(imageHeight: Int, drawnTop: Int, drawnHeight: Int): IntRange {
        val scale = drawnHeight / imageHeight.toDouble()
        return drawnTop + (top * scale).roundToInt() until drawnTop + ((top + height) * scale).roundToInt()
    }
}

/** The bands of an image [imageHeight] rows high, from its top. */
internal fun bandsOf(imageHeight: Int): List<ImageBand> =
    (0 until imageHeight step MAX_BAND_HEIGHT).map { ImageBand(it, minOf(MAX_BAND_HEIGHT, imageHeight - it)) }

/** Whether any of [rows] is on a display [displayHeight] rows high. */
internal fun isOnDisplay(rows: IntRange, displayHeight: Int): Boolean = rows.last >= 0 && rows.first < displayHeight

internal const val MAX_BAND_HEIGHT = 2048
