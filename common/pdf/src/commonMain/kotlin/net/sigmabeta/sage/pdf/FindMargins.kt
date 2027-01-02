package net.sigmabeta.sage.pdf

import androidx.compose.ui.unit.IntRect
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Looks for the blank margins that all Pages of this document share (see [PageMargins]). It renders each Page
 * of the document, and no other, small and one at a time, and keeps none of them. Cancel the caller to stop it.
 * It stops by itself once a Page leaves nothing to trim.
 *
 * A Page that is blank or can't be read doesn't count. When in doubt a mark is taken for music: what is left
 * out is small specks away from everything else, solid dark edges of a scan, and punch holes.
 *
 * It looks at [DocumentRegionDecoder.original], so the paper a reader chose makes no difference.
 *
 * @param eachPage runs each look at a Page, and may wait first, to let tiles on screen go ahead: renders of one
 *   document run one after another.
 */
suspend fun DocumentRegionDecoder.findMargins(
    eachPage: suspend (look: suspend () -> Unit) -> Unit = { look -> look() },
): PageMargins {
    var shared: PageMargins? = null
    for (page in 0 until pageCount) {
        eachPage { original.marginsOfPage(page)?.let { shared = shared?.leastOf(it) ?: it } }
        if (shared == PageMargins.None) break
    }
    return sharedMargins(listOf(shared))
}

/** The margins of one Page, or null when it is blank or can't be read. */
// Whatever is wrong with a Page, an Error in a malformed one too, the others can still be trimmed.
@Suppress("TooGenericExceptionCaught", "SwallowedException")
private suspend fun DocumentRegionDecoder.marginsOfPage(page: Int): PageMargins? = try {
    val width = imageSize.width / pageCount
    val region = IntRect(page * width, 0, (page + 1) * width, imageSize.height)
    val image = decodeRegion(region, sampleSizeToLookAt(maxOf(width, imageSize.height)))
    withContext(Dispatchers.Default) {
        val argb = IntArray(image.width * image.height).also { image.readPixels(it) }
        marginsOf(argb, image.width)
    }
} catch (cancelled: CancellationException) {
    throw cancelled
} catch (failure: Throwable) {
    null
}

/** About a pixel per point of a Page of music: enough to see a staff line, or to tell a page number from a speck. */
private fun sampleSizeToLookAt(longSide: Int): Int {
    var sampleSize = 1
    while (longSide / (sampleSize * 2) >= LEAST_LONG_SIDE) sampleSize *= 2
    return sampleSize
}

private const val LEAST_LONG_SIDE = 700

/**
 * The blank margins of one rendered Page, less a little space around what is on it. Null when there is nothing
 * on it.
 *
 * @param argb the Page's straight (not premultiplied) ARGB pixels.
 */
internal fun marginsOf(argb: IntArray, width: Int): PageMargins? {
    val ink = PageInk.of(argb, width)
    ink.clearScanEdges()
    return ink.bounds()?.let { box ->
        val space = SPACE * ink.unit
        PageMargins(
            left = marginOf(box.left - space, ink.width),
            top = marginOf(box.top - space, ink.height),
            right = marginOf(ink.width - box.right - space, ink.width),
            bottom = marginOf(ink.height - box.bottom - space, ink.height),
        )
    }
}

/** The space left around what is on a Page, in [PageInk.unit]s. */
private const val SPACE = 11f
