package net.sigmabeta.sage.ui.pagestrip

import kotlin.math.floor
import kotlin.math.min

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
 * @property pageCount number of Pages in the Sheet; at least 1.
 * @property pageAspect a Page's `width / height`; every Page shares it.
 * @property viewportWidth the viewport's width.
 * @property viewportHeight the viewport's height.
 * @property zoom the zoom factor; 1 means each Page fits whole in the viewport.
 */
public data class PageStripLayout(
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

    /** One Page's width in zoomed strip coordinates. */
    val pageWidth: Float = min(viewportWidth, viewportHeight * pageAspect) * zoom

    /** The whole strip's width in zoomed strip coordinates. */
    val stripWidth: Float = pageWidth * pageCount

    /**
     * True when the viewport is wider than one height-fitted Page. This compares shapes only, so
     * it does not depend on [zoom].
     */
    val isWide: Boolean = viewportWidth > viewportHeight * pageAspect + EPSILON

    /**
     * How many Pages fit fully in the viewport side by side: `floor(viewportWidth / pageWidth)`,
     * allowing for float error.
     */
    val fullyVisibleCount: Int = floor((viewportWidth + EPSILON) / pageWidth).toInt()

    /** The x where [page] starts, in zoomed strip coordinates. */
    public fun pageStart(page: Int): Float = page * pageWidth

    /** True when the whole of [page] is inside the viewport when the strip sits at [offset]. */
    fun isFullyVisible(page: Int, offset: Float): Boolean {
        val start = pageStart(page)
        return start >= offset - EPSILON && start + pageWidth <= offset + viewportWidth + EPSILON
    }

    /** The Page under the centre of the viewport when the strip sits at [offset]. */
    fun pageUnderViewportCentre(offset: Float): Int =
        floor((offset + viewportWidth / 2f) / pageWidth).toInt().coerceIn(0, pageCount - 1)

    /**
     * Clamps [offset] to `[0, stripWidth - viewportWidth]`. A strip no wider than the viewport is
     * centred instead: the result is then the negative offset `-(viewportWidth - stripWidth) / 2`
     * whatever [offset] was.
     */
    public fun clampOffset(offset: Float): Float =
        if (stripWidth <= viewportWidth + EPSILON) {
            -(viewportWidth - stripWidth) / 2f
        } else {
            offset.coerceIn(0f, stripWidth - viewportWidth)
        }

    internal companion object {
        /** Tolerance for float error when comparing lengths. */
        const val EPSILON = 0.01f
    }
}
