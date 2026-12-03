package net.sigmabeta.sage.ui.pagestrip

import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.SnapSpec
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableIntState
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.layout.ContentScale
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import me.saket.telephoto.ExperimentalTelephotoApi
import me.saket.telephoto.zoomable.HardwareShortcutsSpec
import me.saket.telephoto.zoomable.ZoomSpec
import me.saket.telephoto.zoomable.ZoomableContentLocation
import me.saket.telephoto.zoomable.ZoomableState
import me.saket.telephoto.zoomable.rememberZoomableState

/**
 * The state of a [PageStrip]: the Focused page, whether the strip is zoomed, and the Turn controls.
 *
 * Create one with [rememberPageStripState]. Its Turn properties are false until the strip has a
 * document and a non-zero viewport.
 */
@Stable
class PageStripState internal constructor(
    focusedPageState: MutableIntState,
    internal val zoomableState: ZoomableState,
) {
    private var focusedPageState by focusedPageState

    /** The 0-based Focused page. */
    val focusedPage: Int get() = focusedPageState

    internal var onFocusedPageChange: (Int) -> Unit = {}

    /** What the strip lays out: set through [reshape] once it has a document and a viewport. */
    internal var shape: StripShape? by mutableStateOf(null)
        private set

    /**
     * Where the strip is moving itself to, or null when it isn't. While set, pans and zooms do not
     * count as user scrolls, and a new Turn starts from here.
     */
    private var inFlight: StripPosition? = null

    private var lastScroll: Scroll? = null

    /** True when the strip is zoomed in past its fitted size. */
    val isZoomed: Boolean by derivedStateOf {
        val transformation = zoomableState.contentTransformation
        transformation.isSpecified && isZoomedIn(transformation.scaleMetadata.userZoom)
    }

    /** True when a forward [turn] would move the strip. */
    val canTurnForward: Boolean by derivedStateOf { canTurnIn(TurnDirection.FORWARD) }

    /** True when a backward [turn] would move the strip. */
    val canTurnBackward: Boolean by derivedStateOf { canTurnIn(TurnDirection.BACKWARD) }

    /**
     * Turns one step in [direction], animating for about 250 ms to where [turn] lands, and focuses
     * the target Page. While zoomed, a Turn only resets the zoom.
     */
    suspend fun turn(direction: TurnDirection) {
        if (isZoomed) {
            resetZoom()
            return
        }
        val scroll = currentScroll() ?: return
        // A Turn during another Turn's animation counts from where that one lands, not from mid-way.
        val from = inFlight ?: StripPosition(scroll.offset, focusedPage)
        val target = turn(scroll.layout, from.offset, from.focusedPage, direction)
        moveTo(target, tween(TURN_DURATION_MS, easing = FastOutSlowInEasing))
    }

    /**
     * Animates back to the fitted size, then places the Focused page (the Page that was under the
     * centre) as [placePage] says, so it ends fully visible.
     */
    suspend fun resetZoom() {
        val scroll = currentScroll()
        if (scroll == null) {
            zoomableState.resetZoom()
            return
        }
        val target = placePage(scroll.layout.copy(zoom = 1f), focusedPage)
        holding(target) { zoomableState.resetZoom() }
        moveTo(target, tween(TURN_DURATION_MS, easing = FastOutSlowInEasing))
    }

    /** How far the strip is scrolled, in zoomed strip pixels; 0 before it is shown. */
    internal val scrollOffset: Float get() = currentScroll()?.offset?.coerceAtLeast(0f) ?: 0f

    /** The furthest the strip can scroll, in zoomed strip pixels; 0 before it is shown or when it fits. */
    internal val maxScrollOffset: Float
        get() = currentScroll()?.layout?.let { it.stripWidth - it.viewportWidth }?.coerceAtLeast(0f) ?: 0f

    /** Scrolls by [dx] pixels, as a drag would (positive moves towards the end), and refocuses after it. */
    internal suspend fun scrollBy(dx: Float) {
        zoomableState.panBy(Offset(-dx, 0f), SnapSpec())
    }

    /**
     * Lays the strip out as [shape], with the content at [contentSize] (the strip at its fitted size),
     * and places the Focused page as [placePage] says, without animating: on opening and after a
     * resize. Until telephoto's viewport matches [shape], the strip counts as not shown, so no pan made
     * by the resize moves the focus.
     */
    internal suspend fun reshape(shape: StripShape?, contentSize: Size?) {
        this.shape = shape
        lastScroll = null
        if (shape == null || contentSize == null) return
        zoomableState.setContentLocation(ZoomableContentLocation.unscaledAndTopLeftAligned(contentSize))
        val scroll = snapshotFlow { currentScroll() }.filterNotNull().first()
        moveTo(placePage(scroll.layout, focusedPage), SnapSpec())
    }

    /** Called with every new pan or zoom; updates the Focused page as [focusAfterScroll] says. */
    internal fun onScrolled() {
        val scroll = currentScroll() ?: return
        val previous = lastScroll
        lastScroll = scroll
        if (inFlight != null || previous == null) return
        // Compare in the new zoom's coordinates: the same content x at the viewport's left edge.
        val previousOffset = previous.offset * scroll.layout.zoom / previous.layout.zoom
        setFocusedPage(focusAfterScroll(scroll.layout, previousOffset, scroll.offset, focusedPage))
    }

    /**
     * Moves the strip to [target], which becomes the Focused page at once. A newer move cancels this
     * one (telephoto runs one pan at a time) and takes over [inFlight].
     */
    private suspend fun moveTo(target: StripPosition, animationSpec: AnimationSpec<Offset>) {
        val start = currentScroll() ?: return
        setFocusedPage(target.focusedPage)
        holding(target) { zoomableState.panBy(Offset(start.offset - target.offset, 0f), animationSpec) }
    }

    /** Runs [move] with [target] as [inFlight], so the pans and zooms it makes don't refocus. */
    private suspend fun holding(target: StripPosition, move: suspend () -> Unit) {
        inFlight = target
        try {
            move()
        } finally {
            if (inFlight === target) {
                inFlight = null
                lastScroll = currentScroll()
            }
        }
    }

    private fun setFocusedPage(page: Int) {
        if (page == focusedPageState) return
        focusedPageState = page
        onFocusedPageChange(page)
    }

    private fun canTurnIn(direction: TurnDirection): Boolean {
        val scroll = currentScroll() ?: return false
        return canTurn(scroll.layout, scroll.offset, focusedPage, direction)
    }

    /**
     * The strip's layout at the current zoom and its offset, or null before it is shown and while a
     * resize has reached telephoto but not [reshape].
     */
    // Telephoto marks its coordinate system experimental; its viewport size is the only way to tell
    // that a resize has reached the transformation.
    @OptIn(ExperimentalTelephotoApi::class)
    private fun currentScroll(): Scroll? {
        val shape = shape
        val transformation = zoomableState.contentTransformation
        val isLaidOut = shape != null && transformation.isSpecified &&
            zoomableState.coordinateSystem.viewportSize == shape.viewport
        if (!isLaidOut) return null
        val layout = PageStripLayout(
            pageCount = shape.pageCount,
            pageAspect = shape.pageAspect,
            viewportWidth = shape.viewport.width,
            viewportHeight = shape.viewport.height,
            zoom = transformation.scale.scaleX,
        )
        return Scroll(layout, -transformation.offset.x)
    }

    private class Scroll(val layout: PageStripLayout, val offset: Float)

    internal companion object {
        /** How long a Turn animates. */
        const val TURN_DURATION_MS = 250
    }
}

/** The document's shape and the viewport, in pixels: what the strip needs to lay itself out. */
internal data class StripShape(val pageCount: Int, val pageAspect: Float, val viewport: Size)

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
    val zoomableState = rememberZoomableState(
        zoomSpec = ZoomSpec(maxZoomFactor = maxZoom),
        hardwareShortcutsSpec = HardwareShortcutsSpec(shortcutDetector = PageStripShortcutDetector),
    )
    val state = remember(zoomableState) {
        zoomableState.contentScale = ContentScale.None
        zoomableState.contentAlignment = Alignment.Center
        PageStripState(focusedPage, zoomableState)
    }
    state.onFocusedPageChange = onFocusedPageChange
    return state
}

/** The default deepest zoom: four times the fitted size, matching the region decoder's default scale. */
const val DEFAULT_MAX_ZOOM = 4f
