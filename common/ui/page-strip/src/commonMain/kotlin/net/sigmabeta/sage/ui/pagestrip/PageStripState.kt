package net.sigmabeta.sage.ui.pagestrip

import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableIntState
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.Stable
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import me.saket.telephoto.zoomable.ZoomableState

/**
 * The state of a [PageStrip]: the Focused page, whether the strip is zoomed, and the Turn controls.
 *
 * Create one with [rememberPageStripState]. Its Turn properties are false until the strip has a
 * document and a non-zero viewport. It is a [DocumentStripState] over one document.
 */
@Stable
class PageStripState internal constructor(internal val strip: DocumentStripState) {
    /** The 0-based Focused page. */
    val focusedPage: Int get() = strip.rawFocus.page

    /** True when the strip is zoomed in past its fitted size. */
    val isZoomed: Boolean get() = strip.isZoomed

    /** True when a forward [turn] would move the strip. */
    val canTurnForward: Boolean get() = strip.canTurnForward

    /** True when a backward [turn] would move the strip. */
    val canTurnBackward: Boolean get() = strip.canTurnBackward

    /**
     * Turns one step in [direction], animating for about 250 ms to where [turn] lands, and focuses
     * the target Page. While zoomed, a Turn only resets the zoom.
     */
    suspend fun turn(direction: TurnDirection) = strip.turn(direction)

    /**
     * Animates back to the fitted size, then places the Focused page (the Page that was under the
     * centre) as [placePage] says, so it ends fully visible.
     */
    suspend fun resetZoom() = strip.resetZoom()

    internal val zoomableState: ZoomableState get() = strip.zoomableState

    /** How far the strip is scrolled, in zoomed strip pixels; 0 before it is shown. */
    internal val scrollOffset: Float get() = strip.scrollOffset
}

/** The key of a [PageStrip]'s one document. */
internal object SingleDocument

/** A [PageStrip]'s saved Focused page, seen as a [StripFocus] of its one document. */
private class SingleDocumentFocus(private val page: MutableIntState) : MutableState<StripFocus> {
    override var value: StripFocus
        get() = StripFocus(SingleDocument, page.intValue)
        set(value) {
            page.intValue = value.page
        }

    override fun component1(): StripFocus = value

    override fun component2(): (StripFocus) -> Unit = { value = it }
}

/**
 * Remembers a [PageStripState] that opens on [initialPage] and calls [onFocusedPageChange] whenever
 * the Focused page changes, whether by a Turn, a scroll or a zoom.
 *
 * @param maxZoom the deepest zoom, as a multiple of the fitted size.
 */
@Composable
fun rememberPageStripState(
    initialPage: Int,
    onFocusedPageChange: (Int) -> Unit,
    maxZoom: Float = DEFAULT_MAX_ZOOM,
): PageStripState {
    val focusedPage = rememberSaveable { mutableIntStateOf(initialPage) }
    val zoomableState = rememberStripZoomableState(maxZoom)
    val state = remember(zoomableState) {
        PageStripState(DocumentStripState(SingleDocumentFocus(focusedPage), zoomableState, keepsPlaceOnChange = false))
    }
    state.strip.onFocusedChange = { _, page -> onFocusedPageChange(page) }
    return state
}

/** The default deepest zoom: four times the fitted size, matching the region decoder's default scale. */
const val DEFAULT_MAX_ZOOM = 4f
