package net.sigmabeta.sage.ui.pagestrip

import kotlin.math.floor
import kotlin.math.min

/**
 * The shape of one document (a Sheet) in a [DocumentStripLayout].
 *
 * @property pageCount number of Pages in the document; at least 1.
 * @property pageAspect a Page's `width / height`; every Page of the document shares it.
 */
data class StripDocumentShape(val pageCount: Int, val pageAspect: Float) {
    init {
        require(pageCount >= 1) { "pageCount must be at least 1, was $pageCount" }
        require(pageAspect > 0f) { "pageAspect must be positive, was $pageAspect" }
    }
}

/**
 * A Page addressed by its document and its Page within that document, both 0-based.
 * [DocumentStripLayout.globalIndex] and [DocumentStripLayout.positionOf] convert it to and from the
 * Page's global index along the whole strip.
 */
data class PagePosition(val document: Int, val page: Int)

/**
 * Where a [DocumentStripLayout] sits and which Page is the Focused page.
 *
 * @property offset the zoomed strip x at the viewport's left edge; negative when a short strip is
 *   centred (see [DocumentStripLayout.offsetBounds]).
 * @property focused the Focused page.
 */
data class DocumentStripPosition(val offset: Float, val focused: PagePosition)

/**
 * The geometry of an ordered list of documents (Sheets) laid out as one horizontal strip of Pages
 * inside a viewport, with a [gap] between consecutive documents.
 *
 * Coordinates are those of [PageStripLayout]: x runs left to right along the strip, in the same units
 * as the viewport, and every length and offset is in **zoomed** strip coordinates.
 *
 * Layout at zoom 1: each Page is sized to fit whole in the viewport, so a Page of document `d` is
 * `min(viewportWidth, viewportHeight * documents[d].pageAspect)` wide; Pages of different documents
 * may differ in width. A document's Pages sit edge to edge; [gap] separates one document from the
 * next and never appears inside a document or at either end of the strip.
 *
 * Pages are addressed either as a [PagePosition] or by a 0-based global index that counts every
 * Page of the strip in order; the queries below take global indexes.
 *
 * With one document and no gap this is exactly the strip of a [PageStripLayout].
 *
 * @property documents the documents in strip order; at least one.
 * @property viewportWidth the viewport's width.
 * @property viewportHeight the viewport's height.
 * @property zoom the zoom factor; 1 means each Page fits whole in the viewport.
 * @property gap the space between two documents in **unzoomed** strip units; at [zoom] 2 it is twice
 *   as wide, like the Pages. Zero or more.
 */
data class DocumentStripLayout(
    val documents: List<StripDocumentShape>,
    val viewportWidth: Float,
    val viewportHeight: Float,
    val zoom: Float = 1f,
    val gap: Float = 0f,
) {
    init {
        require(documents.isNotEmpty()) { "documents must not be empty" }
        require(viewportWidth > 0f && viewportHeight > 0f) {
            "viewport must be positive, was ${viewportWidth}x$viewportHeight"
        }
        require(zoom > 0f) { "zoom must be positive, was $zoom" }
        require(gap >= 0f) { "gap must not be negative, was $gap" }
    }

    /** The gap between two documents in zoomed strip coordinates: `gap * zoom`. */
    val zoomedGap: Float = gap * zoom

    /** Each document's Page width, in zoomed strip coordinates. */
    private val pageWidths = FloatArray(documents.size) { document ->
        min(viewportWidth, viewportHeight * documents[document].pageAspect) * zoom
    }

    /** Each document's first Page, as a global index. */
    private val firstPages = IntArray(documents.size)

    /** Where each document starts, in zoomed strip coordinates. */
    private val documentStarts = FloatArray(documents.size)

    init {
        var page = 0
        var x = 0f
        documents.forEachIndexed { document, shape ->
            firstPages[document] = page
            documentStarts[document] = x
            page += shape.pageCount
            x = documentStarts[document] + documentWidth(document) + zoomedGap
        }
    }

    /** How many Pages the whole strip holds. */
    val pageCount: Int = firstPages.last() + documents.last().pageCount

    /** The whole strip's width in zoomed strip coordinates, gaps included. */
    val stripWidth: Float = documentEnd(documents.lastIndex)

    /** The global index of [position]. [position] must be a Page of the strip. */
    fun globalIndex(position: PagePosition): Int {
        require(position.document in documents.indices) { "no document ${position.document}" }
        require(position.page in 0 until documents[position.document].pageCount) { "no Page $position" }
        return firstPages[position.document] + position.page
    }

    /** The [PagePosition] of the Page at global index [page], which must be in `0 until pageCount`. */
    fun positionOf(page: Int): PagePosition {
        require(page in 0 until pageCount) { "no Page $page in a strip of $pageCount" }
        val document = documentOf(page)
        return PagePosition(document, page - firstPages[document])
    }

    /**
     * True when the viewport is wider than one height-fitted Page of [document]. This compares shapes
     * only, so it does not depend on [zoom]. The policy functions ask it of the Focused page's
     * document, so a strip whose documents differ in aspect can be wide for one and narrow for another.
     */
    fun isWide(document: Int): Boolean =
        viewportWidth > viewportHeight * documents[document].pageAspect + EPSILON

    /**
     * How many of [document]'s Pages fit fully in the viewport side by side:
     * `floor(viewportWidth / pageWidth)`, allowing for float error.
     */
    fun fullyVisibleCount(document: Int): Int = floor((viewportWidth + EPSILON) / pageWidths[document]).toInt()

    /** Where [document] starts, in zoomed strip coordinates. */
    fun documentStart(document: Int): Float = documentStarts[document]

    /** Where [document] ends, in zoomed strip coordinates: its start plus its Pages' widths. */
    fun documentEnd(document: Int): Float = documentStarts[document] + documentWidth(document)

    /**
     * The width of the Page at global index [page]. A [page] outside the strip is measured as a Page
     * of the nearest document, so arithmetic just past either end still works.
     */
    fun pageWidth(page: Int): Float = pageWidths[documentOf(page)]

    /**
     * The x where the Page at global index [page] starts. A [page] outside the strip is placed as if
     * the nearest document carried on past its end.
     */
    fun pageStart(page: Int): Float {
        val document = documentOf(page)
        return documentStarts[document] + (page - firstPages[document]) * pageWidths[document]
    }

    /** True when the whole of the Page at global index [page] is inside the viewport at [offset]. */
    fun isFullyVisible(page: Int, offset: Float): Boolean {
        val start = pageStart(page)
        return start >= offset - EPSILON && start + pageWidth(page) <= offset + viewportWidth + EPSILON
    }

    /**
     * The global index of the Page under the centre of the viewport when the strip sits at [offset].
     * A centre in a gap belongs to the nearer Page: each half of the gap goes with its document.
     */
    fun pageUnderViewportCentre(offset: Float): Int {
        val x = offset + viewportWidth / 2f
        val document = documentAt(x)
        val page = floor((x - documentStarts[document]) / pageWidths[document]).toInt()
        return firstPages[document] + page.coerceIn(0, documents[document].pageCount - 1)
    }

    /**
     * The offsets the whole strip may sit at: `[0, stripWidth - viewportWidth]`, or, when the strip
     * is no wider than the viewport, only the negative offset that centres it.
     */
    fun offsetBounds(): ClosedFloatingPointRange<Float> = boundsBetween(0f, stripWidth)

    /** As [offsetBounds], for [document]'s span alone: it starts and ends at that document's edges. */
    fun offsetBoundsWithin(document: Int): ClosedFloatingPointRange<Float> =
        boundsBetween(documentStarts[document], documentEnd(document))

    /** Clamps [offset] to [offsetBounds]. */
    fun clampOffset(offset: Float): Float = offset.coerceIn(offsetBounds())

    /** Clamps [offset] to [offsetBoundsWithin] [document]: the viewport stays inside that document. */
    fun clampOffsetWithin(document: Int, offset: Float): Float = offset.coerceIn(offsetBoundsWithin(document))

    /**
     * The x where the Page at global index [page] ends. It equals [pageStart] of the next Page in the
     * same document, computed the same way.
     */
    internal fun pageEnd(page: Int): Float {
        val document = documentOf(page)
        return documentStarts[document] + (page - firstPages[document] + 1) * pageWidths[document]
    }

    /** The document holding the Page at global index [page]; the nearest one for a [page] outside. */
    internal fun documentOf(page: Int): Int = lastDocumentWhere { page >= firstPages[it] }

    /** [document]'s first Page as a global index, for a [document] coerced into the strip. */
    internal fun firstPageOf(document: Int): Int = firstPages[document.coerceIn(documents.indices)]

    /**
     * Where strip point [x] sits relative to the documents, so the same point can be found again
     * after a re-layout with [pointOf].
     */
    internal fun anchorAt(x: Float): StripAnchor {
        val document = documentAt(x)
        return when {
            document > 0 && x < documentStarts[document] ->
                StripAnchor(document, (x - documentEnd(document - 1)) / zoomedGap, inGapBefore = true)

            document < documents.lastIndex && x > documentEnd(document) ->
                StripAnchor(document + 1, (x - documentEnd(document)) / zoomedGap, inGapBefore = true)

            else -> StripAnchor(document, (x - documentStarts[document]) / documentWidth(document), inGapBefore = false)
        }
    }

    /** The strip x of [anchor] in this layout; its document is coerced into the strip. */
    internal fun pointOf(anchor: StripAnchor): Float {
        val document = anchor.document.coerceIn(documents.indices)
        return if (anchor.inGapBefore && document > 0) {
            documentEnd(document - 1) + anchor.fraction * zoomedGap
        } else {
            documentStarts[document] + anchor.fraction * documentWidth(document)
        }
    }

    private fun documentWidth(document: Int): Float = documents[document].pageCount * pageWidths[document]

    /** The document whose span, widened by half a gap on each side, holds strip point [x]. */
    private fun documentAt(x: Float): Int = lastDocumentWhere { x >= documentStarts[it] - zoomedGap / 2f }

    /**
     * The last document from the second on that [reached] holds for, or the first: [reached] must
     * hold for a run of documents from the second on and then stop, as documents start in order.
     */
    private inline fun lastDocumentWhere(reached: (document: Int) -> Boolean): Int {
        var low = 0
        var high = documents.lastIndex
        while (low < high) {
            val middle = (low + high + 1) ushr 1
            if (reached(middle)) low = middle else high = middle - 1
        }
        return low
    }

    private fun boundsBetween(start: Float, end: Float): ClosedFloatingPointRange<Float> {
        val width = end - start
        return if (width <= viewportWidth + EPSILON) {
            val centred = start - (viewportWidth - width) / 2f
            centred..centred
        } else {
            start..(end - viewportWidth)
        }
    }

    internal companion object {
        /** Tolerance for float error when comparing lengths. */
        const val EPSILON = 0.01f
    }
}

/**
 * A strip point relative to the documents: a [fraction] of [document]'s width from its start, or,
 * when [inGapBefore], a [fraction] of the gap just before [document]. A fraction outside `0..1`
 * reaches past the first or last document.
 */
internal data class StripAnchor(val document: Int, val fraction: Float, val inGapBefore: Boolean)
