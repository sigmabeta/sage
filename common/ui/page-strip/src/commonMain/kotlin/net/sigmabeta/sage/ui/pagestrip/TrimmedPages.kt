package net.sigmabeta.sage.ui.pagestrip

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import net.sigmabeta.sage.pdf.PageMargins
import kotlin.math.ceil
import kotlin.math.floor

/**
 * Where a trimmed document's Pages are. Its tiles are of whole Pages, as without a trim, so a trim that comes or
 * goes needs none decoded again. Each Page then shows its part of them that is left, and no more.
 */
internal class TrimmedPages(
    private val shape: StripShape,
    private val document: Int,
    private val imageSize: IntSize,
) {
    private val margins: PageMargins = shape.marginsOf(document)
    private val pageCount = shape.documents[document].pageCount
    private val fittedPage = shape.fittedPage(document)
    private val top = shape.documentOrigin(document).y
    private val pageWidth = imageSize.width / pageCount

    /** Virtual pixels of the image per fitted content pixel. */
    val virtualPerContentPx: Float = imageSize.height * margins.keptHeight / fittedPage.height

    /** What is left of [page], in virtual pixels, rounded outwards. */
    fun kept(page: Int) = IntRect(
        left = page * pageWidth + floor(margins.left * pageWidth).toInt(),
        top = floor(margins.top * imageSize.height).toInt(),
        right = (page + 1) * pageWidth - floor(margins.right * pageWidth).toInt(),
        bottom = imageSize.height - floor(margins.bottom * imageSize.height).toInt(),
    )

    /** Where the image would start, in content pixels, for [page] to be in its place. */
    fun imageOrigin(page: Int) = Offset(
        x = shape.pageStart(document, page) - (page + margins.left) * pageWidth / virtualPerContentPx,
        y = top - margins.top * imageSize.height / virtualPerContentPx,
    )

    /** [page]'s place, in content pixels, on whole screen pixels as its tiles are (see [tileDestination]). */
    fun place(page: Int, scale: Float, translation: Offset): Rect {
        // The end is the next Page's start, so that the two meet.
        val start = shape.pageStart(document, page)
        val end = shape.pageEnd(document, page)
        return Rect(
            left = snappedToScreen(start, scale, translation.x),
            top = snappedToScreen(top, scale, translation.y),
            right = snappedToScreen(end, scale, translation.x),
            bottom = snappedToScreen(top + fittedPage.height, scale, translation.y),
        )
    }

    /** The Pages that a [viewportWidth] shows a part of. */
    fun onScreen(viewportWidth: Float, scale: Float, translation: Offset): IntRange {
        val start = shape.documentOrigin(document).x
        val first = floor((-translation.x / scale - start) / fittedPage.width).toInt()
        val end = ceil(((viewportWidth - translation.x) / scale - start) / fittedPage.width).toInt()
        return first.coerceAtLeast(0)..(end - 1).coerceAtMost(pageCount - 1)
    }
}

/** Draws what is left of each Page of [tiles]' trimmed document that is on screen. */
internal fun DrawScope.drawTrimmed(pages: TrimmedPages, tiles: DocumentTiles, scale: Float, translation: Offset) {
    for (page in pages.onScreen(size.width, scale, translation)) {
        val kept = pages.kept(page)
        val origin = pages.imageOrigin(page)
        val place = pages.place(page, scale, translation)
        clipRect(place.left, place.top, place.right, place.bottom) {
            tiles.drawn.forEach { tile ->
                val bitmap = tiles.cache.bitmaps[tile]?.takeIf { tile.region.overlaps(kept) } ?: return@forEach
                drawTile(
                    bitmap,
                    tileDestination(tile.region, origin, pages.virtualPerContentPx, scale, translation),
                )
            }
        }
    }
}

/** The tiles at [sampleSize] that cover what [viewport] shows of a trimmed document's Pages. */
internal fun tilesCovering(
    pages: TrimmedPages,
    viewport: Size,
    sampleSize: Int,
    imageSize: IntSize,
    margin: Int,
    scale: Float,
    translation: Offset,
): List<Tile> = pages.onScreen(viewport.width, scale, translation).flatMap { page ->
    val offset = translation + pages.imageOrigin(page) * scale
    val shown = visibleRegion(viewport, scale, offset, pages.virtualPerContentPx, imageSize)
    val kept = pages.kept(page)
    // Nothing of the Page on either side, whose place in the image isn't its place in the strip.
    if (!shown.overlaps(kept)) emptyList() else tilesCovering(shown.intersect(kept), sampleSize, imageSize, margin)
}.distinct()

/**
 * Where a zoomed strip at this spot goes when the [focused] Page's document is trimmed by [new] margins rather than
 * [old]: what is in the middle of the viewport stays there.
 */
internal fun StripSpot.retrimmed(
    focused: PagePosition,
    old: PageMargins,
    new: PageMargins,
    to: DocumentStripLayout,
): StripSpot {
    val from = PageOnStrip(layout, focused)
    val across = old.left + (offset + layout.viewportWidth / 2f - from.left) / from.width * old.keptWidth
    val down = old.top + (layout.viewportHeight / 2f - top - from.top) / from.height * old.keptHeight
    val target = PageOnStrip(to, focused)
    val x = target.left + (across - new.left) / new.keptWidth * target.width
    val y = target.top + (down - new.top) / new.keptHeight * target.height
    return StripSpot(
        layout = to,
        offset = (x - to.viewportWidth / 2f).coerceIn(panBounds(to, focused)),
        top = to.boundTop(to.viewportHeight / 2f - y),
    )
}

/** A Page's place on the whole strip, in zoomed strip coordinates. */
private class PageOnStrip(layout: DocumentStripLayout, position: PagePosition) {
    private val page = layout.globalIndex(position)
    val left = layout.pageStart(page)
    val width = layout.pageWidth(page)
    val height = width / layout.documents[position.document].pageAspect
    val top = (layout.stripHeight - height) / 2f
}
