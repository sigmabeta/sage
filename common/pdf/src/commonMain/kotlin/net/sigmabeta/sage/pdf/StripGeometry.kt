package net.sigmabeta.sage.pdf

import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize

/**
 * The layout of a strip of equally sized Pages, side by side: [filePages] of the file, as indexes from
 * its first Page. Every other Page index here counts from the strip's first. Shared by every platform.
 */
internal class StripGeometry(
    private val filePages: IntRange,
    val pageWidth: Int,
    val pageHeight: Int,
) {
    val pageCount = filePages.last - filePages.first + 1

    init {
        require(pageCount > 0 && pageWidth > 0 && pageHeight > 0) {
            "Empty strip: $pageCount pages of $pageWidth x $pageHeight."
        }
    }

    val imageSize = IntSize(pageCount * pageWidth, pageHeight)

    val pageAspectRatio = pageWidth / pageHeight.toFloat()

    /** The Pages [region] touches, as indexes; empty when it misses the strip. */
    fun pagesIntersecting(region: IntRect): IntRange {
        if (region.right <= 0 || region.left >= imageSize.width) return IntRange.EMPTY
        val first = maxOf(region.left, 0) / pageWidth
        val last = (minOf(region.right, imageSize.width) - 1) / pageWidth
        return first..last
    }

    /** Where the strip's Page [page] is in the file. */
    fun filePage(page: Int): Int = filePages.first + page

    /** Pixels of the decoded result: the region shrunk by [sampleSize], never empty. */
    fun outputSize(region: IntRect, sampleSize: Int): IntSize {
        require(sampleSize >= 1) { "Sample size must be at least 1, was $sampleSize." }
        return IntSize(
            maxOf(1, region.width / sampleSize),
            maxOf(1, region.height / sampleSize),
        )
    }

    /** Where Page [page]'s left edge lands inside the output of [region] at [sampleSize], in pixels. */
    fun pageOffsetX(page: Int, region: IntRect, sampleSize: Int): Float =
        (page * pageWidth - region.left) / sampleSize.toFloat()

    fun pageOffsetY(region: IntRect, sampleSize: Int): Float = -region.top / sampleSize.toFloat()
}

/** Why a document with no pages can't be opened as a strip. */
internal const val NO_PAGES = "The document has no pages."
