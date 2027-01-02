package net.sigmabeta.sage.pdf

import kotlin.math.floor

/**
 * How much of each side of a Page to leave out, in fractions of the Page's width ([left], [right]) and
 * height ([top], [bottom]). One of these is for all of a document's Pages, whatever they are drawn at, so an
 * app can store the four numbers and use them again.
 */
data class PageMargins(val left: Float, val top: Float, val right: Float, val bottom: Float) {
    init {
        require(listOf(left, top, right, bottom).all { it >= 0f } && left + right < 1f && top + bottom < 1f) {
            "Margins must be fractions that leave some of the Page, were $left, $top, $right and $bottom."
        }
    }

    /** The part of the Page's width that is left. */
    val keptWidth: Float get() = 1f - left - right

    /** The part of the Page's height that is left. */
    val keptHeight: Float get() = 1f - top - bottom

    /** The `width / height` that is left of a Page of [pageAspect]. */
    fun trimmedAspect(pageAspect: Float): Float = pageAspect * keptWidth / keptHeight

    companion object {
        /** The whole Page. */
        val None = PageMargins(0f, 0f, 0f, 0f)
    }
}

/**
 * The margins that all Pages can be trimmed by: on each side the least of any Page's. A null is a Page with
 * nothing on it, which doesn't count. At least half of each side is kept, so that a document with only
 * a title on it isn't blown up.
 */
internal fun sharedMargins(pages: Iterable<PageMargins?>): PageMargins {
    val shared = pages.filterNotNull().reduceOrNull(PageMargins::leastOf) ?: return PageMargins.None
    val across = givingWay(shared.left + shared.right)
    val down = givingWay(shared.top + shared.bottom)
    return PageMargins(shared.left * across, shared.top * down, shared.right * across, shared.bottom * down)
}

internal fun PageMargins.leastOf(other: PageMargins) = PageMargins(
    left = minOf(left, other.left),
    top = minOf(top, other.top),
    right = minOf(right, other.right),
    bottom = minOf(bottom, other.bottom),
)

/** What to multiply two opposite margins by that are [trimmed] together. */
private fun givingWay(trimmed: Float): Float = if (trimmed > MOST_TRIMMED) MOST_TRIMMED / trimmed else 1f

/** [pixels] of [side] as a fraction, rounded down, so that it is the same each time and never more. */
internal fun marginOf(pixels: Float, side: Int): Float =
    (floor(pixels / side * STEPS) / STEPS).coerceAtLeast(0f)

private const val MOST_TRIMMED = 0.5f

/** Margins are found to a thousandth of a side: under a point on a Page of music. */
private const val STEPS = 1000f
