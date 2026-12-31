package net.sigmabeta.sage.ui.paper

import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import net.sigmabeta.sage.pdf.DocumentRegionDecoder
import kotlin.math.roundToInt

/**
 * Lays every tile of [inner] on [paper], in its colours, so a strip shows Pages on that paper.
 *
 * SAGE's decoders leave the paper of a typeset Page transparent, so its ink is recoloured and laid on
 * the chosen paper. A scan brings its own paper, off-white and unevenly lit, so that is judged first and
 * taken out: the scan's paper becomes [paper] and its ink stays.
 *
 * Which of the two a Page is, and how its scan is lit, is read once from a small render of the whole
 * Page, the same whichever tile comes first, so the tiles of a Page always agree. That render is the one
 * a page strip asks for first anyway, and is then not repeated. All work on pixels runs on [dispatcher].
 *
 * Closing this closes [inner].
 */
class PagePaperDecoder(
    private val inner: DocumentRegionDecoder,
    private val paper: PagePaper,
    private val dispatcher: CoroutineDispatcher = Dispatchers.Default,
) : DocumentRegionDecoder by inner {
    private val pageWidth = inner.imageSize.width / maxOf(1, inner.pageCount)
    private val pageHeight = inner.imageSize.height
    private val overviewSampleSize = overviewSampleSize(pageHeight)

    private val overviews = Mutex()

    /** The scans among the Pages seen so far, null for the others. Only touched while holding [overviews]. */
    private val scans = mutableMapOf<Int, ScannedPaper?>()

    override suspend fun decodeRegion(region: IntRect, sampleSize: Int): ImageBitmap {
        val pages = pagesIn(region)
        val isOverview = sampleSize == overviewSampleSize && !pages.isEmpty() && region == regionOf(pages.first)
        var overview: ImageBitmap? = null
        val seen = overviews.withLock {
            if (isOverview) overview = lookAt(pages.first)
            for (page in pages) if (page !in scans) lookAt(page)
            pages.associateWith { scans[it] }
        }
        val ink = overview ?: inner.decodeRegion(region, sampleSize)
        return withContext(dispatcher) { lay(ink, region, sampleSize, seen) }
    }

    /** Renders all of [page] small, and notes what paper it brings. */
    private suspend fun lookAt(page: Int): ImageBitmap {
        val overview = inner.decodeRegion(regionOf(page), overviewSampleSize)
        if (page !in scans) {
            scans[page] = withContext(dispatcher) { ScannedPaper.of(overview.argbPixels(), overview.width) }
        }
        return overview
    }

    private fun lay(ink: ImageBitmap, region: IntRect, sampleSize: Int, seen: Map<Int, ScannedPaper?>): ImageBitmap {
        val tile = inkOnPaper(ink, paper)
        for ((page, scan) in seen) {
            if (scan != null) layScan(tile, ink, scan, region.translate(-page * pageWidth, 0), sampleSize)
        }
        return tile
    }

    /** Redraws the columns of [tile] that show one scanned Page. [region] is the tile's, from that Page's corner. */
    private fun layScan(tile: ImageBitmap, ink: ImageBitmap, scan: ScannedPaper, region: IntRect, sampleSize: Int) {
        val left = (-region.left / sampleSize.toFloat()).roundToInt().coerceIn(0, ink.width)
        val right = ((pageWidth - region.left) / sampleSize.toFloat()).roundToInt().coerceIn(left, ink.width)
        if (left == right) return
        val area = PageArea(
            left = (region.left + left * sampleSize) / pageWidth.toFloat(),
            top = region.top / pageHeight.toFloat(),
            right = (region.left + right * sampleSize) / pageWidth.toFloat(),
            bottom = (region.top + ink.height * sampleSize) / pageHeight.toFloat(),
        )
        val argb = ink.argbPixels(left, right - left)
        scan.recolour(argb, right - left, area, paper)
        val columns = imageBitmapOf(argb, right - left, ink.height)
        Canvas(tile).drawImageRect(
            image = columns,
            dstOffset = IntOffset(left, 0),
            dstSize = IntSize(columns.width, columns.height),
            paint = Paint(),
        )
    }

    private fun regionOf(page: Int) = IntRect(page * pageWidth, 0, (page + 1) * pageWidth, pageHeight)

    private fun pagesIn(region: IntRect): IntRange {
        val left = maxOf(region.left, 0)
        val right = minOf(region.right, inner.imageSize.width)
        return if (left < right) left / pageWidth..(right - 1) / pageWidth else IntRange.EMPTY
    }
}

/** The tallest a Page is rendered to judge its paper, in pixels: the size of a page strip's first layer. */
private const val OVERVIEW_MAX_HEIGHT = 512

private fun overviewSampleSize(pageHeight: Int): Int {
    var sampleSize = 1
    while (pageHeight / sampleSize > OVERVIEW_MAX_HEIGHT) sampleSize *= 2
    return sampleSize
}
