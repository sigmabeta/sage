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
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.layout.ContentScale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import me.saket.telephoto.ExperimentalTelephotoApi
import me.saket.telephoto.zoomable.HardwareShortcutsSpec
import me.saket.telephoto.zoomable.ZoomSpec
import me.saket.telephoto.zoomable.ZoomableContentLocation
import me.saket.telephoto.zoomable.ZoomableState
import me.saket.telephoto.zoomable.rememberZoomableState
import kotlin.math.abs
import kotlin.math.min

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

    /** What the strip lays out: set by [onMeasured] as the strip is measured. */
    internal var shape: StripShape? by mutableStateOf(null)
        private set

    /**
     * Where the strip is drawn ahead of telephoto, or null when it is drawn where telephoto has it:
     * where a resize put it, from the frame the new size is laid out, or where a finger is paging
     * it. [settleHeld] then moves telephoto's offset there and clears it, once no finger holds it.
     */
    private var held: Scroll? by mutableStateOf(null)

    /** Whether [PageStrip]'s `snapToPages` is on. */
    internal var snapToPages: Boolean by mutableStateOf(true)

    /**
     * True when horizontal drags lock to whole Pages: [snapToPages] is on, the viewport is narrow
     * (a Page fills its width, as in portrait, so [PageStripLayout.isWide] is false) and the strip
     * isn't zoomed.
     */
    internal val isPaging: Boolean by derivedStateOf {
        snapToPages && !isZoomed && shape?.layout()?.isWide == false
    }

    /** True while a finger pages the strip through [held], so [settleHeld] leaves it alone. */
    private var dragging: Boolean by mutableStateOf(false)

    /**
     * True while any pointer is down on the strip, set by [PageStrip]. Outside a paging drag,
     * telephoto owns that gesture, so a resize doesn't hold the strip ahead of it: moving telephoto
     * there would cancel the gesture.
     */
    internal var pointerDown: Boolean = false

    /** The settle animating the strip onto a Page after a paging drag or gesture, while it runs. */
    private var pagingSettle: Job? = null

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
        awaitHeld()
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
        awaitHeld()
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
        awaitHeld()
        zoomableState.panBy(Offset(-dx, 0f), SnapSpec())
    }

    /**
     * Called as the strip is measured at [newShape], before telephoto sees the new viewport. On
     * opening, the Focused page is placed as [placePage] says; on a resize, the strip goes where
     * [resize] says. Either position is drawn from this very frame (see [applyTransformation]), and
     * [settleHeld] then moves telephoto's offset there, so no frame shows telephoto's interim
     * position. A Turn in flight is re-anchored: its target is resized and the strip lands there.
     */
    internal fun onMeasured(newShape: StripShape) = Snapshot.withoutReadObservation {
        val oldShape = shape
        if (newShape == oldShape) return@withoutReadObservation
        // Telephoto still has the old viewport here, so this is the position drawn last frame.
        val old = currentScroll()
        zoomableState.setContentLocation(ZoomableContentLocation.unscaledAndTopLeftAligned(newShape.contentSize))
        shape = newShape
        val layout = newShape.layout(zoom = old?.layout?.zoom ?: 1f)
        val sameDocument = oldShape != null &&
            oldShape.pageCount == newShape.pageCount && oldShape.pageAspect == newShape.pageAspect
        val pending = held
        held = when {
            old == null || !sameDocument -> Scroll(layout, placePage(layout, focusedPage).offset)

            // Telephoto owns a gesture in progress and keeps its own offset through the resize. A
            // finger resting during a Turn or a settle leaves that move to be re-anchored below.
            pointerDown && !dragging && inFlight == null -> null

            // Nothing moves sideways (a height change in a narrow viewport): telephoto keeps the
            // offset as it is, and a Turn in flight carries on.
            old.layout.sameAcrossAs(layout) -> pending?.let { Scroll(layout, it.offset) }

            else -> {
                val anchor = inFlight ?: StripPosition(old.offset, focusedPage)
                Scroll(layout, resize(old.layout, anchor.offset, layout, anchor.focusedPage).offset)
            }
        }
    }

    /**
     * Moves telephoto's offset to each position left in [held] by a resize or a paging drag, once
     * no finger holds it, then clears it. The strip already draws that position, so the move shows
     * nothing. Runs for as long as the strip is shown.
     */
    internal suspend fun settleHeld() {
        snapshotFlow { held?.takeIf { !dragging } }.collectLatest { target -> if (target != null) settle(target) }
    }

    /**
     * Starts a paging drag from where the strip is drawn, interrupting a settle or a Turn; false
     * before the strip is shown. Telephoto's own motion is stopped in [scope].
     */
    internal fun startDrag(scope: CoroutineScope): Boolean {
        val from = currentScroll() ?: return false
        pagingSettle?.cancel()
        dragging = true
        held = from
        // A Turn or a fling still moving telephoto would fight the move to where the drag ends.
        scope.launch { panTelephotoBy(0f) }
        return true
    }

    /**
     * Stops a paging settle where it is, for a press that may become a new drag, and starts the
     * drag; false when no settle is running. The caller ends the press with [endDrag].
     */
    internal fun catchSettle(scope: CoroutineScope): Boolean =
        pagingSettle?.isActive == true && startDrag(scope)

    /** Moves a paging drag by [dx] pixels of finger movement (positive is rightwards), clamped. */
    internal fun dragBy(dx: Float) {
        val from = held?.takeIf { dragging } ?: return
        held = Scroll(from.layout, from.layout.clampOffset(from.offset - dx))
    }

    /**
     * Ends a paging drag released at [velocity] (finger pixels per second, positive rightwards):
     * telephoto is moved to where the finger left the strip, and the strip then settles where
     * [pageAfterDrag] says, with [flingVelocity] as its threshold, as a Turn does, focusing that
     * Page. From then on a zoom, a key or a resize sees telephoto's own offset. The settle is in
     * flight from the release, so a Turn counts from it and a resize re-anchors it.
     */
    internal fun endDrag(scope: CoroutineScope, velocity: Float, flingVelocity: Float) {
        val from = held?.takeIf { dragging }
        dragging = false
        if (from == null) return
        val target = pageAfterDrag(from.layout, from.offset, focusedPage, -velocity, flingVelocity)
        setFocusedPage(target.focusedPage)
        inFlight = target
        pagingSettle = scope.launch { settleOnPage(target) }
    }

    /**
     * Once telephoto has the released position, animates onto [claim]'s Page as placed in the layout
     * the strip has then. Does nothing if a Turn has taken over [inFlight] meanwhile, or the strip
     * has been zoomed.
     */
    private suspend fun settleOnPage(claim: StripPosition) {
        try {
            awaitHeld()
            val start = currentScroll()?.takeIf { inFlight === claim && !isZoomed } ?: return
            val target = placePage(start.layout, claim.focusedPage)
            setFocusedPage(target.focusedPage)
            holding(target) {
                zoomableState.panBy(
                    Offset(start.offset - target.offset, 0f),
                    tween(TURN_DURATION_MS, easing = FastOutSlowInEasing),
                )
            }
        } finally {
            if (inFlight === claim) {
                inFlight = null
                lastScroll = currentScroll()
            }
        }
    }

    /**
     * Ends a paging drag that was cancelled (the strip left the screen, or its gesture was taken):
     * the strip stays where the finger left it.
     */
    internal fun cancelDrag() {
        dragging = false
    }

    /** Called as the strip leaves the screen: nothing it held can be settled any more. */
    internal fun onDetached() {
        dragging = false
        held = null
        pointerDown = false
    }

    /**
     * After a gesture the strip didn't drag (a pinch or a double tap), and once telephoto has
     * stopped: while paging, settles on the Page under the centre if the strip is between Pages.
     */
    internal suspend fun settleAfterGesture() {
        // Telephoto starts its fling or zoom settle a frame after the gesture ends.
        withFrameNanos { }
        snapshotFlow { zoomableState.isAnimationRunning }.first { !it }
        val scroll = currentScroll()?.takeIf { isPaging && !dragging && held == null && inFlight == null } ?: return
        val target = placePage(scroll.layout, scroll.layout.pageUnderViewportCentre(scroll.offset))
        if (abs(target.offset - scroll.offset) <= PageStripLayout.EPSILON) return
        pagingSettle = currentCoroutineContext()[Job]
        moveTo(target, tween(TURN_DURATION_MS, easing = FastOutSlowInEasing))
    }

    private suspend fun settle(target: Scroll) {
        // A zoom since the position was held (a pinch in the frame after a release) has moved
        // telephoto's offset into another coordinate system: leave the offset to telephoto.
        val transformation = zoomableState.contentTransformation
        if (transformation.isSpecified && transformation.scale.scaleX != target.layout.zoom) {
            if (held === target) held = null
            return
        }
        // A move already in flight (a Turn, or the settle after a paging drag) keeps its claim.
        if (inFlight == null) {
            holding(StripPosition(target.offset, focusedPage)) { panTelephotoTo(target) }
        } else {
            panTelephotoTo(target)
        }
        if (held === target) {
            held = null
            lastScroll = currentScroll()
        }
    }

    /** Snaps telephoto's offset to [target], retrying while telephoto cancels the pan. */
    private suspend fun panTelephotoTo(target: Scroll) {
        var moved = false
        while (!moved && held === target) {
            val from = snapshotFlow { telephotoScroll()?.takeIf { it.layout.sameViewportAs(target.layout) } }
                .filterNotNull()
                .first()
            if (abs(from.offset - target.offset) <= PageStripLayout.EPSILON) break
            moved = panTelephotoBy(from.offset - target.offset)
        }
    }

    /**
     * Snaps telephoto's offset by [dx] and returns true, or returns false when telephoto cancelled
     * the pan: it rescales its offset when the content size changes, cancelling any running pan.
     */
    @Suppress("SwallowedException") // A cancelled pan is retried; a cancelled caller still throws.
    private suspend fun panTelephotoBy(dx: Float): Boolean = try {
        zoomableState.panBy(Offset(dx, 0f), SnapSpec())
        true
    } catch (cancelled: CancellationException) {
        currentCoroutineContext().ensureActive()
        false
    }

    /** Waits for a resize to finish settling, so a move starts from telephoto's real offset. */
    private suspend fun awaitHeld() {
        if (held != null) snapshotFlow { held }.first { it == null }
    }

    /**
     * Applies the strip's pan and zoom to its content: telephoto's transformation, except that the
     * horizontal offset is the one [currentScroll] reports, so a resize shows in the frame it's laid
     * out in.
     */
    internal fun applyTransformation(scope: GraphicsLayerScope) {
        val transformation = zoomableState.contentTransformation
        scope.scaleX = transformation.scale.scaleX
        scope.scaleY = transformation.scale.scaleY
        scope.translationX = -(currentScroll()?.offset ?: -transformation.offset.x)
        scope.translationY = transformation.offset.y
        scope.transformOrigin = TransformOrigin(0f, 0f)
    }

    /** The content's translation on screen, as [applyTransformation] draws it. */
    internal val drawnOffset: Offset
        get() {
            val transformation = zoomableState.contentTransformation
            val x = currentScroll()?.let { -it.offset } ?: transformation.offset.x
            return Offset(x, transformation.offset.y)
        }

    /** Called with every new pan or zoom; updates the Focused page as [focusAfterScroll] says. */
    internal fun onScrolled() {
        // A resize never moves the focus; its settling pans don't count either.
        val scroll = currentScroll()?.takeIf { held == null } ?: return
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
        awaitHeld()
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
     * The strip's layout at the current zoom and its offset as drawn, or null before it is shown.
     * Right after a resize this is where the resize put the strip, ahead of telephoto.
     */
    private fun currentScroll(): Scroll? {
        val shape = shape ?: return null
        val transformation = zoomableState.contentTransformation
        // A held position is only good for the viewport and zoom it was made for.
        val stillFits = held?.layout?.let { layout ->
            layout.sameViewportAs(shape.layout()) &&
                (!transformation.isSpecified || layout.zoom == transformation.scale.scaleX)
        } == true
        return held?.takeIf { stillFits } ?: telephotoScroll()
    }

    /**
     * The layout and offset as telephoto has them, or null before it is shown and while telephoto's
     * viewport differs from [shape].
     */
    // Telephoto marks its coordinate system experimental; its viewport size is the only way to tell
    // that a resize has reached the transformation.
    @OptIn(ExperimentalTelephotoApi::class)
    private fun telephotoScroll(): Scroll? {
        val shape = shape
        val transformation = zoomableState.contentTransformation
        val isLaidOut = shape != null && transformation.isSpecified &&
            zoomableState.coordinateSystem.viewportSize == shape.viewport
        if (!isLaidOut) return null
        return Scroll(shape.layout(zoom = transformation.scale.scaleX), -transformation.offset.x)
    }

    private class Scroll(val layout: PageStripLayout, val offset: Float)

    internal companion object {
        /** How long a Turn animates. */
        const val TURN_DURATION_MS = 250
    }
}

/** The document's shape and the viewport, in pixels: what the strip needs to lay itself out. */
internal data class StripShape(val pageCount: Int, val pageAspect: Float, val viewport: Size) {
    /** A Page's size at zoom 1: as large as fits whole in the viewport. */
    val fittedPage: Size
        get() {
            val width = min(viewport.width, viewport.height * pageAspect)
            return Size(width, width / pageAspect)
        }

    /** The whole strip at zoom 1, as telephoto's content. */
    val contentSize: Size get() = fittedPage.let { Size(it.width * pageCount, it.height) }

    fun layout(zoom: Float = 1f) = PageStripLayout(pageCount, pageAspect, viewport.width, viewport.height, zoom)
}

private fun PageStripLayout.sameViewportAs(other: PageStripLayout) =
    viewportWidth == other.viewportWidth && viewportHeight == other.viewportHeight

/** True when the strip's horizontal geometry is the same in both: only the height changed, if anything. */
private fun PageStripLayout.sameAcrossAs(other: PageStripLayout) =
    viewportWidth == other.viewportWidth && pageWidth == other.pageWidth && zoom == other.zoom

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
        // The strip draws the transformation itself, so a resize can move it in the same frame.
        autoApplyTransformations = false,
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
