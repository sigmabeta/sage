package net.sigmabeta.sage.ui.pagestrip

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.round

/**
 * The sample size to decode at: the largest power of two no greater than the number of
 * virtual-image pixels behind one screen pixel, and at least 1.
 *
 * @param imageHeight the virtual image's height, in virtual pixels.
 * @param fittedStripHeight the strip's height on screen at zoom 1, in screen pixels.
 * @param zoom the zoom on top of the fitted size.
 */
internal fun sampleSizeFor(imageHeight: Int, fittedStripHeight: Float, zoom: Float): Int {
    val virtualPerScreen = imageHeight / (fittedStripHeight * zoom)
    var sampleSize = 1
    while (sampleSize * 2 <= virtualPerScreen) sampleSize *= 2
    return sampleSize
}

/**
 * The part of the virtual image the viewport shows, in virtual pixels, clipped to the image.
 *
 * The strip's content is drawn at its fitted size and then transformed like a graphics layer with
 * its origin at the top left: a content point `p` lands on screen at `p * scale + offset`.
 *
 * @param viewport the viewport, in screen pixels.
 * @param scale the content's scale on screen; 1 at the fitted size.
 * @param offset the content's translation on screen.
 * @param virtualPerContentPx virtual pixels per fitted content pixel.
 * @param imageSize the virtual image.
 */
internal fun visibleRegion(
    viewport: Size,
    scale: Float,
    offset: Offset,
    virtualPerContentPx: Float,
    imageSize: IntSize,
): IntRect {
    val toVirtual = virtualPerContentPx / scale
    val left = floor(-offset.x * toVirtual).toInt().coerceIn(0, imageSize.width)
    val top = floor(-offset.y * toVirtual).toInt().coerceIn(0, imageSize.height)
    val right = ceil((viewport.width - offset.x) * toVirtual).toInt().coerceIn(left, imageSize.width)
    val bottom = ceil((viewport.height - offset.y) * toVirtual).toInt().coerceIn(top, imageSize.height)
    return IntRect(left, top, right, bottom)
}

/** Decoded pixels per side of a full tile. A tile spans `TILE_SIZE * sampleSize` virtual pixels. */
internal const val TILE_SIZE = 512

/** One decodable piece of the virtual image: [region] in virtual pixels, shrunk by [sampleSize]. */
internal data class Tile(val region: IntRect, val sampleSize: Int)

/**
 * The fixed grid tiles at [sampleSize] that cover [region] grown by [margin] virtual pixels on every
 * side. The grid starts at the image's top left, each tile spans `tileSize * sampleSize` virtual
 * pixels, and tiles on the image's right and bottom edges are cut to [imageSize]. An empty [region]
 * needs no tiles.
 */
internal fun tilesCovering(
    region: IntRect,
    sampleSize: Int,
    imageSize: IntSize,
    margin: Int,
    tileSize: Int = TILE_SIZE,
): List<Tile> {
    if (region.width <= 0 || region.height <= 0) return emptyList()
    val span = tileSize * sampleSize
    val firstColumn = (region.left - margin).coerceAtLeast(0) / span
    val lastColumn = ((region.right + margin).coerceAtMost(imageSize.width) - 1) / span
    val firstRow = (region.top - margin).coerceAtLeast(0) / span
    val lastRow = ((region.bottom + margin).coerceAtMost(imageSize.height) - 1) / span
    return (firstRow..lastRow).flatMap { row ->
        (firstColumn..lastColumn).map { column ->
            val left = column * span
            val top = row * span
            Tile(
                IntRect(left, top, minOf(left + span, imageSize.width), minOf(top + span, imageSize.height)),
                sampleSize,
            )
        }
    }
}

/**
 * Where a tile of [region] is drawn in the strip's content, in content pixels, so that on screen its
 * edges fall on whole pixels.
 *
 * The content is transformed like a graphics layer (see [visibleRegion]): a content point `p` lands on
 * screen at `p * scale + translation`. Each edge goes to the screen pixel boundary nearest its exact
 * place, and back into content pixels. An edge between screen pixels would be drawn part-covered,
 * antialiased, by both tiles that share it, letting what's under them show through as a faint seam.
 * Neighbouring tiles share an edge's virtual pixel, so they get the same boundary: they meet with no
 * gap or overlap, and each is within half a screen pixel of its exact place.
 *
 * @param region the tile, in virtual pixels.
 * @param origin where the document's image starts in the strip, in content pixels.
 * @param virtualPerContentPx virtual pixels per fitted content pixel.
 * @param scale the content's scale on screen; 1 at the fitted size.
 * @param translation the content's translation on screen.
 */
internal fun tileDestination(
    region: IntRect,
    origin: Offset,
    virtualPerContentPx: Float,
    scale: Float,
    translation: Offset,
): Rect {
    fun edge(virtual: Int, start: Float, shift: Float): Float =
        snappedToScreen(start + virtual / virtualPerContentPx, scale, shift)
    return Rect(
        edge(region.left, origin.x, translation.x),
        edge(region.top, origin.y, translation.y),
        edge(region.right, origin.x, translation.x),
        edge(region.bottom, origin.y, translation.y),
    )
}

/** [content], a place in content pixels along one axis, moved to the nearest whole screen pixel. */
internal fun snappedToScreen(content: Float, scale: Float, shift: Float): Float =
    (round(content * scale + shift) - shift) / scale

/** The tallest a base-layer page is decoded, in pixels. */
internal const val BASE_MAX_HEIGHT = 512

/**
 * The low-resolution layer drawn under the sharp tiles, so a pan never shows a blank: one tile per
 * Page at the smallest power-of-two sample size that brings a Page within [BASE_MAX_HEIGHT] pixels.
 * It depends only on the image, so it is decoded once.
 */
internal fun baseTiles(imageSize: IntSize, pageCount: Int): List<Tile> {
    var sampleSize = 1
    while (imageSize.height / sampleSize > BASE_MAX_HEIGHT) sampleSize *= 2
    val pageWidth = imageSize.width / pageCount
    return List(pageCount) { page ->
        val right = if (page == pageCount - 1) imageSize.width else (page + 1) * pageWidth
        Tile(IntRect(page * pageWidth, 0, right, imageSize.height), sampleSize)
    }
}
