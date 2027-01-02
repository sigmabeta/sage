package net.sigmabeta.sage.ui.pagestrip

import androidx.compose.ui.geometry.Size
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Where a strip is drawn.
 *
 * @property layout the strip, zoomed, in its viewport.
 * @property offset the zoomed strip x at the viewport's left edge.
 * @property top the strip's top edge, down from the viewport's.
 */
internal data class StripSpot(val layout: DocumentStripLayout, val offset: Float, val top: Float) {
    fun isAt(other: StripSpot): Boolean = layout.zoom == other.layout.zoom &&
        layout.viewport == other.layout.viewport && layout.documents == other.layout.documents &&
        abs(offset - other.offset) < SAME_PLACE && abs(top - other.top) < SAME_PLACE

    /** This in [viewport], with the point in its middle still there, whether or not that is within bounds. */
    fun centredIn(viewport: Size): StripSpot {
        val to = layout.inViewport(viewport)
        val x = to.pointOf(layout.anchorAt(offset + layout.viewportWidth / 2f))
        val y = (layout.viewportHeight / 2f - top) / layout.stripHeight * to.stripHeight
        return StripSpot(to, x - to.viewportWidth / 2f, to.viewportHeight / 2f - y)
    }

    private companion object {
        /** Closer than this, in pixels, the strip hasn't been moved. */
        const val SAME_PLACE = 0.5f
    }
}

/** Where the strip was [at], and where that is in a viewport of another size. */
internal class ResizeOrigin(val at: StripSpot, private val spotIn: (Size) -> StripSpot) {
    fun spotIn(viewport: Size): StripSpot = spotIn.invoke(viewport)

    /**
     * Where the strip is in [viewport] when it has moved to [now] since, by a scroll or a zoom. It goes on
     * from [spotIn], no further than the strip's ends.
     *
     * The pointers that moved it were seen in the old viewport, stretched to the new one in each direction by
     * itself (see [settledSize]). So is the move, and what is under a finger stays there. A zoom does that too:
     * it is around the same place in both viewports, as the difference between the two grows with the zoom.
     */
    fun moved(now: StripSpot, viewport: Size): StripSpot {
        val placed = spotIn(viewport)
        val layout = placed.layout.copy(zoom = now.layout.zoom)
        val zoomed = now.layout.zoom / at.layout.zoom
        val across = (now.offset - at.offset * zoomed) * viewport.width / now.layout.viewportWidth
        val down = (now.top - at.top * zoomed) * viewport.height / now.layout.viewportHeight
        return StripSpot(
            layout = layout,
            offset = layout.clampOffset(placed.offset * zoomed + across),
            top = layout.boundTop(placed.top * zoomed + down),
        )
    }

    /** The same origin for a strip that is [at] another spot now. */
    fun from(at: StripSpot) = ResizeOrigin(at, spotIn)

    companion object {
        /** A strip at rest [at] a spot with [focused] focused goes where [placeAfterResize] says. */
        fun atRest(at: StripSpot, focused: PagePosition) = ResizeOrigin(at) { viewport ->
            val centred = at.centredIn(viewport)
            val layout = centred.layout
            StripSpot(
                layout = layout,
                offset = placeAfterResize(at.layout, at.offset, layout, focused).offset,
                top = layout.boundTop(centred.top),
            )
        }
    }
}

/** A move the strip makes by itself, such as a Turn. Each of its ends goes to its own place in another viewport. */
internal class Flight(private val from: ResizeOrigin, private val to: ResizeOrigin) {
    fun spotIn(viewport: Size, now: StripSpot): StripSpot {
        if (now.layout.zoom != to.at.layout.zoom) return from.moved(now, viewport)
        val start = from.at.offset
        val distance = to.at.offset - start
        val part = if (abs(distance) < 1f) 1f else ((now.offset - start) / distance).coerceIn(0f, 1f)
        val end = to.spotIn(viewport)
        val first = from.spotIn(viewport).offset
        return end.copy(offset = first + (end.offset - first) * part)
    }
}

internal val DocumentStripLayout.viewport: Size get() = Size(viewportWidth, viewportHeight)

private fun DocumentStripLayout.inViewport(viewport: Size): DocumentStripLayout =
    copy(viewportWidth = viewport.width, viewportHeight = viewport.height)

/** The tallest Page's height, in zoomed strip coordinates. */
internal val DocumentStripLayout.stripHeight: Float
    get() = documents.indices.maxOf { pageWidth(firstPageOf(it)) / documents[it].pageAspect }

/** [top] with no more space above or below than there must be. A strip that fits is centred, as telephoto does. */
internal fun DocumentStripLayout.boundTop(top: Float): Float {
    val space = viewportHeight - stripHeight
    return if (space < 0f) {
        top.coerceIn(space, 0f)
    } else {
        ((viewportHeight.roundToInt() - stripHeight.roundToInt()) / 2f).roundToInt().toFloat()
    }
}
