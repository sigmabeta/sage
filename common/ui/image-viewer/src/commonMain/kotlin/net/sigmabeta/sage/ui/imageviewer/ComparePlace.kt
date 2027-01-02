package net.sigmabeta.sage.ui.imageviewer

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.unit.DpRect
import androidx.compose.ui.unit.height
import androidx.compose.ui.unit.width
import kotlin.math.roundToInt

/**
 * How the reader has zoomed: [scale] in dp of the display for each dp of the image, and the point of the image, in
 * its dp, that is in the middle of the display. It names no display, so the same zoom finds the same place again
 * on one of another size.
 */
internal data class Zoom(val scale: Float, val centre: Offset)

/**
 * An image of size [image], in dp, on a [viewport] in pixels. A null [Zoom] is Fit: the whole image, which is also
 * the smallest scale.
 *
 * @param largestScale the scale zooming ends at, unless Fit is larger still.
 */
internal data class CompareView(
    val image: Size,
    val viewport: Size,
    val density: Float,
    val largestScale: Float = Float.POSITIVE_INFINITY,
) {
    val fit: Float = minOf(
        (viewport.width / density - 2 * FIT_MARGIN_DP) / image.width,
        (viewport.height / density - 2 * FIT_MARGIN_DP) / image.height,
        LARGEST_FIT,
    ).coerceAtLeast(SMALLEST_FIT)

    private val largest = maxOf(fit, largestScale)

    fun scaleOf(zoom: Zoom?): Float = zoom?.scale?.coerceIn(fit, largest) ?: fit

    fun isZoomed(zoom: Zoom?): Boolean = scaleOf(zoom) > fit

    /** Where the image's top left corner is from the viewport's, in pixels. */
    fun offsetOf(zoom: Zoom?): Offset {
        val place = placeAt(scaleOf(zoom))
        return if (zoom == null) place.opening else place.clamp(middle - zoom.centre * (scaleOf(zoom) * density))
    }

    /** [zoom] made [factor] times as large, with what is at [around] staying there. Back near Fit, it is Fit. */
    fun zoomBy(zoom: Zoom?, factor: Float, around: Offset): Zoom? {
        val from = scaleOf(zoom)
        val wanted = from * factor
        val to = if (factor < 1f && isNearFit(wanted)) fit else wanted.coerceIn(fit, largest)
        return if (to == from) zoom else zoomAt(to, around - (around - offsetOf(zoom)) * (to / from))
    }

    /** [zoom] as it is, or Fit when it can't be told from that. */
    fun snap(zoom: Zoom?): Zoom? = zoom?.takeUnless { isNearFit(scaleOf(it)) }

    private fun isNearFit(scale: Float) = scale <= fit * NEAR_FIT

    /** [zoom] moved by [delta] pixels, as far as the image's edges allow. */
    fun panBy(zoom: Zoom?, delta: Offset): Zoom? {
        val from = offsetOf(zoom)
        val scale = scaleOf(zoom)
        val to = placeAt(scale).clamp(from + delta)
        return if (to == from) zoom else zoomAt(scale, to)
    }

    /**
     * The zoom to a changed [area]: at least twice Fit, and up to [CLOSE_SCALE] while the area still fits with a
     * margin around it. The area is in the middle, or starts at the margin where it is larger than the display.
     */
    fun zoomTo(area: DpRect): Zoom? {
        val display = viewport / density
        val width = area.width.value
        val height = area.height.value
        val close = minOf(
            CLOSE_SCALE,
            display.width / (width + 2 * AREA_MARGIN_DP),
            display.height / (height + 2 * AREA_MARGIN_DP),
        )
        val scale = maxOf(2 * fit, close).coerceIn(fit, largest)
        val topLeft = Offset(
            x = startOf(area.left.value, width, scale, display.width),
            y = startOf(area.top.value, height, scale, display.height),
        )
        return zoomAt(scale, topLeft * density)
    }

    /** Where the image starts for an area at [start], [length] long, to be in sight on [display]; all in dp. */
    private fun startOf(start: Float, length: Float, scale: Float, display: Float): Float {
        val space = if (length * scale <= display) (display - length * scale) / 2f else AREA_MARGIN_DP
        return space - start * scale
    }

    /** What is shown when a motion from [from] to [to] is [done] of the way. */
    fun between(from: Zoom?, to: Zoom?, done: Float): Zoom {
        val start = shown(from)
        val end = shown(to)
        val scale = start.scale + (end.scale - start.scale) * done
        // The corner goes straight, whatever the display, so one point of the image stays where it is.
        val middle = start.centre * (start.scale * (1f - done)) + end.centre * (end.scale * done)
        return Zoom(scale, middle / scale)
    }

    /** [zoom] as this viewport allows it. */
    private fun shown(zoom: Zoom?): Zoom = scaleOf(zoom).let { Zoom(it, centreAt(it, offsetOf(zoom))) }

    /** The zoom at [scale] with the image's corner at [topLeft], as far as its edges allow; null for Fit. */
    private fun zoomAt(scale: Float, topLeft: Offset): Zoom? =
        if (scale <= fit) null else Zoom(scale, centreAt(scale, placeAt(scale).clamp(topLeft)))

    private fun centreAt(scale: Float, topLeft: Offset) = (middle - topLeft) / (scale * density)

    private val middle get() = Offset(viewport.width / 2f, viewport.height / 2f)

    private fun placeAt(scale: Float) = ImagePlace(pixels(image, scale), viewport)

    /** What [size], in dp of the image, takes at [scale]. Whole pixels, so that both versions end alike. */
    fun pixels(size: Size, scale: Float): Size = Size(
        width = (size.width * density * scale).roundToInt().toFloat(),
        height = (size.height * density * scale).roundToInt().toFloat(),
    )
}

/** The size that holds both images from the same top left corner. */
internal fun sizeOfBoth(before: Size?, after: Size?): Size = Size(
    width = maxOf(before?.width ?: 0f, after?.width ?: 0f),
    height = maxOf(before?.height ?: 0f, after?.height ?: 0f),
)

/** The scale at which one of the image's pixels covers 16 of the display's, for [pixelsPerDp] of them in a dp. */
internal fun largestScale(pixelsPerDp: Float, density: Float): Float = LARGEST_PIXEL * pixelsPerDp / density

/** Whether one of the image's pixels is large enough at [scale] to be a square rather than a blur. */
internal fun isSharp(scale: Float, pixelsPerDp: Float, density: Float): Boolean =
    scale * density / pixelsPerDp >= SHARP_PIXEL

/**
 * [areas] in the order zooming visits them. First the cause, which is usually the topmost: the leftmost of those
 * that start close to the top of the topmost one. Then the others from top to bottom.
 */
internal fun changesInOrder(areas: List<DpRect>): List<DpRect> {
    val top = areas.minOfOrNull { it.top.value } ?: return emptyList()
    val first = areas.filter { it.top.value < top + SAME_LINE_DP }.minBy { it.left.value }
    return listOf(first) + (areas - first).sortedWith(compareBy({ it.top.value }, { it.left.value }))
}

/** Kept free on each side of the whole image. */
private const val FIT_MARGIN_DP = 8f
private const val LARGEST_FIT = 2f

/** For a display with no room at all, which a window can be for a moment. */
private const val SMALLEST_FIT = 0.01f

/** Up to this many times Fit, the image is as good as fitted. */
private const val NEAR_FIT = 1.05f

private const val AREA_MARGIN_DP = 24f
private const val CLOSE_SCALE = 4f
private const val SAME_LINE_DP = 24f

/** Display pixels for one of the image's. */
private const val LARGEST_PIXEL = 16f
private const val SHARP_PIXEL = 6f
