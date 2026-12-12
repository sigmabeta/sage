package net.sigmabeta.sage.ui.pagestrip

/**
 * The geometry of a Sheet laid out as one horizontal strip of Pages inside a viewport.
 *
 * Coordinates: x runs left to right along the strip, in the same units as the viewport. Every
 * length here, including [pageWidth], [stripWidth] and any offset passed to the policy functions,
 * is in **zoomed** strip coordinates: at [zoom] 2 a Page is twice as wide as at zoom 1, and an
 * offset is the zoomed strip x at the viewport's left edge.
 *
 * Layout at zoom 1: each Page is sized to fit whole in the viewport, so its width is
 * `min(viewportWidth, viewportHeight * pageAspect)`. Pages sit edge to edge with no gaps.
 *
 * This is the one-document case of [DocumentStripLayout]: every query here, and every policy
 * function taking a [PageStripLayout], runs on that layout with one document and no gap.
 *
 * @property pageCount number of Pages in the Sheet; at least 1.
 * @property pageAspect a Page's `width / height`; every Page shares it.
 * @property viewportWidth the viewport's width.
 * @property viewportHeight the viewport's height.
 * @property zoom the zoom factor; 1 means each Page fits whole in the viewport.
 */
data class PageStripLayout(
    val pageCount: Int,
    val pageAspect: Float,
    val viewportWidth: Float,
    val viewportHeight: Float,
    val zoom: Float = 1f,
) {
    init {
        require(pageCount >= 1) { "pageCount must be at least 1, was $pageCount" }
        require(pageAspect > 0f) { "pageAspect must be positive, was $pageAspect" }
        require(viewportWidth > 0f && viewportHeight > 0f) {
            "viewport must be positive, was ${viewportWidth}x$viewportHeight"
        }
        require(zoom > 0f) { "zoom must be positive, was $zoom" }
    }

    /** The same strip as a [DocumentStripLayout] of one document with no gap. */
    internal val asDocumentStrip: DocumentStripLayout = DocumentStripLayout(
        documents = listOf(StripDocumentShape(pageCount, pageAspect)),
        viewportWidth = viewportWidth,
        viewportHeight = viewportHeight,
        zoom = zoom,
    )

    /** One Page's width in zoomed strip coordinates. */
    val pageWidth: Float = asDocumentStrip.pageWidth(0)

    /** The whole strip's width in zoomed strip coordinates. */
    val stripWidth: Float = asDocumentStrip.stripWidth

    /**
     * True when the viewport is wider than one height-fitted Page. This compares shapes only, so
     * it does not depend on [zoom].
     */
    val isWide: Boolean = asDocumentStrip.isWide(0)

    /**
     * How many Pages fit fully in the viewport side by side: `floor(viewportWidth / pageWidth)`,
     * allowing for float error.
     */
    val fullyVisibleCount: Int = asDocumentStrip.fullyVisibleCount(0)

    /** The x where [page] starts, in zoomed strip coordinates. */
    fun pageStart(page: Int): Float = asDocumentStrip.pageStart(page)

    /** True when the whole of [page] is inside the viewport when the strip sits at [offset]. */
    fun isFullyVisible(page: Int, offset: Float): Boolean = asDocumentStrip.isFullyVisible(page, offset)

    /** The Page under the centre of the viewport when the strip sits at [offset]. */
    fun pageUnderViewportCentre(offset: Float): Int = asDocumentStrip.pageUnderViewportCentre(offset)

    /**
     * Clamps [offset] to `[0, stripWidth - viewportWidth]`. A strip no wider than the viewport is
     * centred instead: the result is then the negative offset `-(viewportWidth - stripWidth) / 2`
     * whatever [offset] was.
     */
    fun clampOffset(offset: Float): Float = asDocumentStrip.clampOffset(offset)

    internal companion object {
        /** Tolerance for float error when comparing lengths. */
        const val EPSILON = DocumentStripLayout.EPSILON
    }
}
