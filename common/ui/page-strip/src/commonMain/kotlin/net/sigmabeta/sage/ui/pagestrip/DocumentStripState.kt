package net.sigmabeta.sage.ui.pagestrip

import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.SnapSpec
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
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
import net.sigmabeta.sage.pdf.PageMargins
import kotlin.math.abs
import kotlin.math.min

/**
 * A Focused page in a [DocumentStrip]: the document's key and the 0-based Page within it.
 *
 * @property key the [StripDocument.key] of the document.
 * @property page the 0-based Page.
 */
data class StripFocus(val key: Any, val page: Int)

/**
 * The state of a [DocumentStrip]: the Focused page, whether the strip is zoomed, and the Turn controls.
 *
 * Create one with [rememberDocumentStripState]. Its Turn properties are false until the strip has
 * documents and a non-zero viewport. [PageStrip]'s [PageStripState] is one of these over a single
 * document.
 */
@Stable
class DocumentStripState internal constructor(
    private val focusHolder: MutableState<StripFocus>,
    internal val zoomableState: ZoomableState,
    private val keepsPlaceOnChange: Boolean,
) {
    /** The Focused page as stored: the requested one until the strip resolves it against its documents. */
    internal val rawFocus: StripFocus get() = focusHolder.value

    /**
     * The Focused page, or null before the strip has laid out documents that hold it. Its page is
     * within its document's Page count as the strip knows it.
     */
    val focused: StripFocus?
        get() {
            val shape = shape ?: return null
            val position = focusPosition(shape) ?: return null
            return StripFocus(shape.keys[position.document], position.page)
        }

    /**
     * How many Pages wide the strip lays out document [key]: its real Page count once it has opened,
     * even if it is closed or fails to open later, and [StripDocument.pageCount] until then or when
     * its [StripDocument.config] changes. Null before the strip has laid the document out.
     */
    fun pageCountOf(key: Any): Int? {
        val shape = shape ?: return null
        return shape.documents.getOrNull(shape.keys.indexOf(key))?.pageCount
    }

    internal var onFocusedChange: (key: Any, page: Int) -> Unit = { _, _ -> }

    /** Runs each time the reader moves the strip: see [DocumentStrip]'s `onMove`. */
    internal var onMove: () -> Unit = {}

    /** Runs each time the strip places its Pages: a test seam, for counting how often it does. */
    internal var onPagesPlaced: () -> Unit = {}

    /** True while [onMeasured] runs. */
    private var measuring = false

    /** The latest focus change made while measuring, not yet reported. */
    private var pendingNotice: StripFocus? by mutableStateOf(null)

    /** The focus [onFocusedChange] was last called with. */
    private var lastReported: StripFocus? = null

    /**
     * What the strip lays out, at the size it last settled at: set by [onMeasured] as the strip is measured.
     * While the strip's size changes it is drawn at another: see [resizing].
     */
    internal var shape: StripShape? by mutableStateOf(null)
        private set

    /**
     * Where the strip is ahead of telephoto, or null when it is where telephoto has it:
     * where a resize or a re-layout put it, from the frame it is laid out, or where a finger is
     * paging it. [settleHeld] then moves telephoto's offset there and clears it, once no finger
     * holds it.
     */
    private var held: Scroll? by mutableStateOf(null)

    /** Whether the strip's `snapToPages` is on. */
    internal var snapToPages: Boolean by mutableStateOf(true)

    /**
     * True when horizontal drags lock to whole Pages: [snapToPages] is on, the viewport is narrow for
     * the Focused page's document (a Page fills its width, as in portrait) and the strip isn't zoomed.
     */
    internal val isPaging: Boolean by derivedStateOf {
        val shape = shape
        val position = shape?.let(::focusPosition)
        snapToPages && !isZoomed && shape != null && position != null && !shape.isWide(position.document)
    }

    /** True while [easeHeldTo] moves [held], so [settleHeld] leaves it alone. */
    private var easing: Boolean by mutableStateOf(false)

    /** True while a finger pages the strip through [held], so [settleHeld] leaves it alone. */
    private var dragging: Boolean by mutableStateOf(false)

    /**
     * True while any pointer is down on the strip, set by the strip's gesture handler. The strip doesn't
     * settle at a new size meanwhile: telephoto would cancel the gesture.
     */
    internal var pointerDown: Boolean by mutableStateOf(false)

    /** The strip's size while it changes, and where the strip is drawn meanwhile. */
    internal val resizing = StripResize()

    /** The tiles of all documents being decoded now. */
    internal val tileWork = TileWork()

    /** The settle animating the strip onto a Page after a paging drag or gesture, while it runs. */
    private var pagingSettle: Job? = null

    /**
     * Where the strip is moving itself to, or null when it isn't. While set, pans and zooms do not
     * count as user scrolls, and a new Turn starts from here.
     */
    private var inFlight: DocumentStripPosition? by mutableStateOf(null)

    private var lastScroll: Scroll? = null

    /**
     * The document whose span telephoto may pan in, or null for the whole strip: what [panBounds]
     * says, applied by [applyPanBounds] between gestures.
     */
    private var panSpan: Any? by mutableStateOf(null)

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
     * the target Page; at a document's end that is the next or previous document. While zoomed, a
     * Turn only resets the zoom.
     */
    suspend fun turn(direction: TurnDirection) {
        if (isZoomed) resetZoom() else turnUnzoomed(direction)
    }

    private suspend fun turnUnzoomed(direction: TurnDirection) {
        awaitHeld()
        val scroll = currentScroll()
        val position = focusPosition()
        if (scroll == null || position == null) return
        // A Turn during another Turn's animation counts from where that one lands, not from mid-way.
        val from = inFlight ?: DocumentStripPosition(scroll.offset, position)
        val target = turn(scroll.layout, from.offset, from.focused, direction)
        moveTo(target, tween(TURN_DURATION_MS, easing = FastOutSlowInEasing))
    }

    /**
     * Animates back to the fitted size, then places the Focused page (the Page that was under the
     * centre) as [placePage] says, so it ends fully visible.
     */
    suspend fun resetZoom() {
        awaitHeld()
        val scroll = currentScroll()
        val position = focusPosition()
        if (scroll == null || position == null) {
            zoomableState.resetZoom()
            return
        }
        val target = placePage(scroll.layout.copy(zoom = 1f), position)
        holding(target) { zoomableState.resetZoom() }
        moveTo(target, tween(TURN_DURATION_MS, easing = FastOutSlowInEasing))
    }

    /**
     * How far the strip is scrolled within the bounds pans have now (see [appliedBounds]), in zoomed
     * strip pixels as drawn; 0 before it is shown.
     */
    internal val scrollOffset: Float
        get() {
            val scroll = resizing.liveViewport?.let(::spotIn) ?: return 0f
            val bounds = appliedBounds(scroll.layout)
            return (scroll.offset - bounds.start).coerceIn(0f, maxOf(0f, bounds.endInclusive - bounds.start))
        }

    /**
     * The furthest the strip can scroll within the bounds pans have now, in zoomed strip pixels; 0
     * before it is shown or when it fits.
     */
    internal val maxScrollOffset: Float
        get() {
            val bounds = appliedBounds(resizing.liveViewport?.let(::spotIn)?.layout ?: return 0f)
            return (bounds.endInclusive - bounds.start).coerceAtLeast(0f)
        }

    /**
     * The offsets telephoto lets pans reach now: the document pans are confined to ([panSpan]), or
     * the whole strip. They follow [panBounds] once a gesture has ended.
     */
    private fun appliedBounds(layout: DocumentStripLayout): ClosedFloatingPointRange<Float> {
        val document = panSpan?.let { shape?.keys?.indexOf(it) }?.takeIf { it in layout.documents.indices }
        return if (document == null) layout.offsetBounds() else layout.offsetBoundsWithin(document)
    }

    /**
     * The strip at the size it last settled at: its layout at the current zoom and its offset, or null
     * before it is shown.
     */
    internal val drawnScroll: Pair<DocumentStripLayout, Float>?
        get() = currentScroll()?.let { it.layout to it.offset }

    /** Scrolls by [dx] pixels as drawn, as a drag would (positive moves towards the end), and refocuses after it. */
    internal suspend fun scrollBy(dx: Float) {
        awaitHeld()
        // Telephoto's pixels are those of the size the strip last settled at.
        val settled = resizing.settled?.width ?: return
        val live = resizing.live?.width?.takeIf { it > 0 } ?: return
        zoomableState.panBy(Offset(-dx * settled / live, 0f), SnapSpec())
    }

    /** The strip at the size it last settled at, or null before it is shown. */
    private fun spot(): StripSpot? = currentScroll()?.let { scroll ->
        val transformation = zoomableState.contentTransformation
        val top = scroll.top ?: if (transformation.isSpecified) transformation.offset.y else 0f
        StripSpot(scroll.layout, scroll.offset, top)
    }

    /** Where the strip is drawn in [viewport], the size it has now, or null before it is shown. */
    internal fun spotIn(viewport: Size): StripSpot? {
        val now = spot()
        val position = focusPosition()
        return if (now == null || position == null) null else resizing.spotIn(viewport, now, position)
    }

    /** Called as the strip is measured at [size]: returns the size to lay out telephoto at. See [StripResize]. */
    internal fun onSized(size: IntSize): IntSize {
        val (now, position) = Snapshot.withoutReadObservation { spot() to focusPosition() }
        return resizing.onSized(size, now, position)
    }

    /** Settles the strip at each new size once it and the strip are still. Runs for as long as the strip is shown. */
    internal suspend fun settleSize() = resizing.settleWhenStill { isMoving }

    private val isMoving: Boolean
        get() = pointerDown || dragging || easing || held != null || inFlight != null ||
            zoomableState.isAnimationRunning

    /** True when the strip is laid out, no finger is on it, nothing moves it, and its size isn't changing. */
    internal val isAtRest: Boolean get() = shape != null && !isMoving && resizing.live == resizing.settled

    /**
     * Called as the strip is measured at [newShape], before telephoto sees the new viewport. On
     * opening, the Focused page is placed as [placePage] says; once the strip has settled at another
     * size, it stays where [spotIn] had drawn it. When the documents change (a [DocumentStrip] learns a
     * real shape, or its list changes), the Focused page is found again by its key and stays where it is
     * on screen (see [relayout]). Any of these is drawn from this very frame (see [drawnOffset]), and
     * [settleHeld] then moves telephoto's offset there, so no frame shows telephoto's interim
     * position.
     */
    internal fun onMeasured(newShape: StripShape) {
        measuring = true
        try {
            measure(newShape)
        } finally {
            measuring = false
        }
    }

    private fun measure(newShape: StripShape) = Snapshot.withoutReadObservation {
        val oldShape = shape
        if (newShape == oldShape) return@withoutReadObservation
        // Telephoto still has the old viewport here, so this is the position drawn last frame.
        val old = currentScroll()
        val from = spot()
        val drawn = spotIn(newShape.viewport)
        val oldFocus = oldShape?.let(::focusPosition)
        if (keepsPlaceOnChange) refocusByKey(oldShape, newShape)
        shape = newShape
        if (panSpan != null && panSpan !in newShape.keys) panSpan = null
        zoomableState.setContentLocation(contentLocation(newShape, panSpan))
        val layout = newShape.layout(zoom = old?.layout?.zoom ?: 1f)
        val focus = focusPosition(newShape) ?: return@withoutReadObservation
        val sameDocuments = oldShape != null && oldShape.sameDocumentsAs(newShape)
        val flight = inFlight
        held = when {
            old == null || oldShape == null || oldFocus == null -> Scroll(layout, placePage(layout, focus).offset)

            from != null && flight == null && newShape.isRetrimOf(oldShape) ->
                retrimmed(from, oldShape, oldFocus, newShape, layout)

            !sameDocuments && !keepsPlaceOnChange -> Scroll(layout, placePage(layout, focus).offset)

            !sameDocuments -> Scroll(layout, keptInPlace(oldShape, old, oldFocus, newShape, layout))

            // A move that began in the very frame the strip settled in: it lands.
            flight != null || drawn == null -> {
                val anchor = flight ?: DocumentStripPosition(old.offset, focus)
                Scroll(layout, resize(old.layout, anchor.offset, layout, anchor.focused).offset)
            }

            // Unzoomed, telephoto centres the strip up and down by itself.
            else -> Scroll(layout, drawn.offset, top = drawn.top.takeIf { isZoomedIn(layout.zoom) })
        }
        if (sameDocuments && from != null && drawn != null) {
            resizing.onSettled(from, drawn)
        } else {
            resizing.onDocumentsChanged(spot(), focus)
        }
        if (keepsPlaceOnChange) confirmFocusedPage(newShape)
    }

    /**
     * Where the strip sits once documents of [newShape] are trimmed otherwise than in [oldShape], where it was
     * [from] with [focused] focused. Zoomed, what is in the middle stays there. Otherwise the Focused page does, as
     * when documents change, and is placed on a Page while paging.
     */
    private fun retrimmed(
        from: StripSpot,
        oldShape: StripShape,
        focused: PagePosition,
        newShape: StripShape,
        layout: DocumentStripLayout,
    ): Scroll = when {
        isZoomedIn(layout.zoom) -> {
            val old = oldShape.marginsOf(focused.document)
            val spot = from.retrimmed(focused, old, newShape.marginsOf(focused.document), layout)
            Scroll(layout, spot.offset, spot.top)
        }

        snapToPages && !newShape.isWide(focused.document) -> Scroll(layout, placePage(layout, focused).offset)

        else -> Scroll(layout, keptInPlace(oldShape, Scroll(from.layout, from.offset), focused, newShape, layout))
    }

    /**
     * Where the strip sits after its documents change from [oldShape]'s to [newShape]'s, as it sat at
     * [old] with [oldFocus] focused: a Turn in flight lands on its target; otherwise the Focused page
     * stays where it is on screen. A change of viewport in the same frame is then applied as
     * [resize] says.
     */
    private fun keptInPlace(
        oldShape: StripShape,
        old: Scroll,
        oldFocus: PagePosition,
        newShape: StripShape,
        layout: DocumentStripLayout,
    ): Float {
        val focus = focusPosition(newShape)
        // A move onto the Focused page (such as a settle) follows it as found again, which may be a
        // requested Page the old shape had clamped; a Turn's target is found again by its key.
        val flight = inFlight?.let { flight ->
            val key = oldShape.keys[flight.focused.document]
            if (flight.focused == oldFocus) {
                focus
            } else {
                newShape.keys.indexOf(key).takeIf { it >= 0 }?.let { PagePosition(it, flight.focused.page) }
            }
        }
        inFlight = null
        return when {
            flight != null -> {
                val target = placePage(layout, flight)
                setFocused(newShape, target.focused)
                target.offset
            }

            focus == null -> layout.clampOffset(old.offset)

            else -> {
                // The new documents at the old viewport, so the Focused page is kept first, then resized.
                val between = newShape.layout(zoom = old.layout.zoom, viewport = old.layout.viewport)
                val survived = oldShape.keys[oldFocus.document] == newShape.keys[focus.document] &&
                    oldFocus.page == focus.page
                val kept = relayout(old.layout, old.offset, oldFocus.takeIf { survived }, between, focus).offset
                if (between.viewport == layout.viewport) kept else resize(between, kept, layout, focus).offset
            }
        }
    }

    /**
     * When the Focused page's document has left [newShape], focuses the nearest document left in the
     * list: the first one after it that remains, on its first Page, or else the nearest before it,
     * on its last. A key the strip has never laid out goes to the first document.
     */
    private fun refocusByKey(oldShape: StripShape?, newShape: StripShape) {
        val raw = rawFocus
        if (raw.key in newShape.keys) return
        val keys = oldShape?.keys.orEmpty()
        val oldIndex = keys.indexOf(raw.key)
        if (oldIndex < 0) {
            setRawFocus(StripFocus(newShape.keys.first(), 0))
            return
        }
        val next = (oldIndex + 1 until keys.size).map { keys[it] }.firstOrNull { it in newShape.keys }
        val previous = (oldIndex - 1 downTo 0).map { keys[it] }.firstOrNull { it in newShape.keys }
        setRawFocus(
            when {
                next != null -> StripFocus(next, 0)
                previous != null -> StripFocus(previous, LAST_PAGE)
                else -> StripFocus(newShape.keys.first(), 0)
            },
        )
    }

    /**
     * Once the Focused page's document has opened, a requested Page past its end (such as
     * [LAST_PAGE]) becomes the Page it resolves to.
     */
    private fun confirmFocusedPage(shape: StripShape) {
        val position = focusPosition(shape) ?: return
        if (shape.opened[position.document] && position.page != rawFocus.page) {
            setRawFocus(StripFocus(shape.keys[position.document], position.page))
        }
    }

    /**
     * Moves telephoto's offset to each position left in [held] by a resize or a paging drag, once
     * no finger holds it, then clears it. The strip already draws that position, so the move shows
     * nothing. Runs for as long as the strip is shown.
     */
    internal suspend fun settleHeld() {
        snapshotFlow { held?.takeIf { !dragging && !easing } }.collectLatest { target ->
            if (target != null) settle(target)
        }
    }

    /**
     * Keeps telephoto's pan bounds on what [panBounds] says: the Focused page's document while zoomed
     * in a viewport narrow for it, the whole strip otherwise. Telephoto clamps every pan, fling and
     * zoom to its content's bounds, so the strip hands it that document's span as its content. The
     * span changes only between gestures and animations, because telephoto re-bases its offset when
     * its content moves; the strip draws where it was ([held]) and moves telephoto back there. Runs
     * for as long as the strip is shown.
     */
    internal suspend fun applyPanBounds() {
        snapshotFlow { PanSpanRequest(wantedPanSpan()).takeIf { !telephotoBusy() } }
            .filterNotNull()
            .collect { request -> confinePansTo(request.key)?.let { easeHeldTo(it) } }
    }

    /**
     * Eases what's drawn from [held] to [target] over [BOUNDS_EASE_MS], then leaves [target] held for
     * [settleHeld] to move telephoto there (telephoto, clamped to its new bounds, is already there). A
     * finger coming down ends the easing at [target] at once.
     */
    private suspend fun easeHeldTo(target: Scroll) {
        val from = held?.offset ?: return
        easing = true
        try {
            var start = -1L
            var fraction = 0f
            while (fraction < 1f && !pointerDown && held?.layout === target.layout) {
                withFrameNanos { now ->
                    if (start < 0) start = now
                    fraction = ((now - start) / NANOS_PER_MS / BOUNDS_EASE_MS).coerceAtMost(1f)
                }
                val eased = FastOutSlowInEasing.transform(fraction)
                held = Scroll(target.layout, from + (target.offset - from) * eased)
            }
        } finally {
            if (held?.layout === target.layout) held = target
            easing = false
        }
    }

    /** The document [panBounds] confines pans to now, or null for the whole strip. */
    private fun wantedPanSpan(): Any? {
        val shape = shape
        val scroll = currentScroll()
        val position = shape?.let(::focusPosition)
        if (shape == null || scroll == null || position == null) return null
        val confined = shape.documents.size > 1 && panBounds(scroll.layout, position) != scroll.layout.offsetBounds()
        return shape.keys[position.document].takeIf { confined }
    }

    internal fun telephotoBusy(): Boolean = (pointerDown && !dragging) || zoomableState.isAnimationRunning

    /**
     * Hands telephoto [key]'s span (or the whole strip) as its content, holding what's drawn where it
     * was. Returns where the new bounds clamp it to, when that differs, for the caller to move there.
     */
    private fun confinePansTo(key: Any?): Scroll? = Snapshot.withoutReadObservation {
        val shape = shape
        if (key == panSpan || shape == null) return@withoutReadObservation null
        val from = currentScroll()
        panSpan = key
        zoomableState.setContentLocation(contentLocation(shape, key))
        val position = focusPosition(shape)
        if (from == null || position == null) return@withoutReadObservation null
        held = from
        val clamped = from.offset.coerceIn(panBounds(from.layout, position))
        Scroll(from.layout, clamped).takeIf { abs(clamped - from.offset) > DocumentStripLayout.EPSILON }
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
        val position = focusPosition() ?: return
        val target = pageAfterDrag(from.layout, from.offset, position, -velocity, flingVelocity)
        setFocused(target.focused)
        inFlight = target
        pagingSettle = scope.launch { settleOnPage(target) }
    }

    /**
     * Once telephoto has the released position, animates onto [claim]'s Page as placed in the layout
     * the strip has then. Does nothing if a Turn has taken over [inFlight] meanwhile, or the strip
     * has been zoomed.
     */
    private suspend fun settleOnPage(claim: DocumentStripPosition) {
        try {
            awaitHeld()
            val start = currentScroll()?.takeIf { inFlight === claim && !isZoomed } ?: return
            val target = placePage(start.layout, claim.focused)
            setFocused(target.focused)
            flying(target) {
                holding(target) {
                    zoomableState.panBy(
                        Offset(start.offset - target.offset, 0f),
                        tween(TURN_DURATION_MS, easing = FastOutSlowInEasing),
                    )
                }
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

    /**
     * Called when the strip has no documents left: nothing is laid out, focused or turnable until
     * documents arrive again, when the strip opens as it first did.
     */
    internal fun onEmptied(scope: CoroutineScope) = Snapshot.withoutReadObservation {
        if (shape == null) return@withoutReadObservation
        pagingSettle?.cancel()
        shape = null
        held = null
        inFlight = null
        lastScroll = null
        panSpan = null
        dragging = false
        resizing.reset()
        // A focus moved by the last measure means nothing now, and with no shape it would be
        // reported as its raw request.
        pendingNotice = null
        lastReported = null
        // Documents added later open unzoomed, as on first open, not at a stale zoom and offset. The
        // reset needs the old content: with none, telephoto keeps its offset for the next.
        scope.launch {
            zoomableState.resetZoom(SnapSpec())
            if (shape == null) zoomableState.setContentLocation(ZoomableContentLocation.Unspecified)
        }
    }

    /** Called as the strip leaves the screen: nothing it held can be settled any more. */
    internal fun onDetached() {
        dragging = false
        held = null
        pointerDown = false
        resizing.reset()
    }

    /**
     * After a gesture the strip didn't drag (a tap, a pinch or a double tap), and once telephoto has
     * stopped: while paging, settles on the Page under the centre if the strip is between Pages.
     */
    internal suspend fun settleAfterGesture() {
        // Telephoto starts its fling or zoom settle a frame after the gesture ends.
        withFrameNanos { }
        snapshotFlow { zoomableState.isAnimationRunning }.first { !it }
        restOnPage { scroll -> scroll.layout.positionOf(scroll.layout.pageUnderViewportCentre(scroll.offset)) }
    }

    /**
     * Each time the strip has settled at another size: while paging, moves onto the Focused page if the strip is
     * between Pages, as it can be when a Page was narrower than the viewport before. Runs for as long as the
     * strip is shown.
     */
    internal suspend fun settleOnPageWhenResized() {
        snapshotFlow { resizing.settled }.filterNotNull().collectLatest {
            // The strip is laid out at the new size in this frame, and telephoto is moved there after it.
            withFrameNanos { }
            awaitHeld()
            // A gesture settles the strip itself as it ends.
            if (!pointerDown) restOnPage { focusPosition() }
        }
    }

    /** While paging and if nothing moves the strip, Turns it onto [page] if it isn't there. */
    private suspend fun restOnPage(page: (Scroll) -> PagePosition?) {
        val isStill = isPaging && !dragging && held == null && inFlight == null && !zoomableState.isAnimationRunning
        val scroll = currentScroll()?.takeIf { isStill } ?: return
        val target = placePage(scroll.layout, page(scroll) ?: return)
        if (abs(target.offset - scroll.offset) > DocumentStripLayout.EPSILON) {
            pagingSettle = currentCoroutineContext()[Job]
            moveTo(target, tween(TURN_DURATION_MS, easing = FastOutSlowInEasing))
        }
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
        val position = focusPosition()
        if (inFlight == null && position != null) {
            holding(DocumentStripPosition(target.offset, position)) { panTelephotoTo(target) }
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
            val from = snapshotFlow { telephotoScroll()?.takeIf { it.layout.viewport == target.layout.viewport } }
                .filterNotNull()
                .first()
            val right = from.offset - target.offset
            val down = target.top?.let { it - zoomableState.contentTransformation.offset.y } ?: 0f
            if (abs(right) <= DocumentStripLayout.EPSILON && abs(down) <= DocumentStripLayout.EPSILON) break
            moved = panTelephotoBy(right, down)
        }
    }

    /**
     * Snaps telephoto's offset by [right] and [down] and returns true, or returns false when telephoto cancelled
     * the pan: it rescales its offset when the content size changes, cancelling any running pan.
     */
    @Suppress("SwallowedException") // A cancelled pan is retried; a cancelled caller still throws.
    private suspend fun panTelephotoBy(right: Float, down: Float = 0f): Boolean = try {
        zoomableState.panBy(Offset(right, down), SnapSpec())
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
     * The content's translation at the size the strip last settled at: telephoto's, except that the offset
     * is the one [currentScroll] reports, so a strip laid out anew shows there in the same frame.
     */
    internal val drawnOffset: Offset
        get() {
            val transformation = zoomableState.contentTransformation
            val scroll = currentScroll() ?: return transformation.offset
            return Offset(-scroll.offset, scroll.top ?: transformation.offset.y)
        }

    /** The content's translation as drawn in [viewport], the size the strip has now. */
    internal fun drawnOffsetIn(viewport: Size): Offset =
        spotIn(viewport)?.let { Offset(-it.offset, it.top) } ?: drawnOffset

    /** Called with every new pan or zoom; updates the Focused page as [focusAfterScroll] says. */
    internal fun onScrolled() {
        // A resize never moves the focus; its settling pans don't count either.
        val scroll = currentScroll()?.takeIf { held == null } ?: return
        val previous = lastScroll
        lastScroll = scroll
        val position = focusPosition()
        // Telephoto's own offset change as the strip settles at another size isn't a scroll either.
        val counts = inFlight == null && previous != null && previous.layout.documents == scroll.layout.documents &&
            previous.layout.viewport == scroll.layout.viewport
        if (!counts || position == null) return
        // By what is drawn, which is at another size while the strip is being resized.
        val before = drawn(previous, position)
        val now = drawn(scroll, position)
        // Compare in the new zoom's coordinates: the same content x at the viewport's left edge.
        val previousOffset = before.offset * now.layout.zoom / before.layout.zoom
        setFocused(focusAfterScroll(now.layout, previousOffset, now.offset, position))
    }

    /** Where the strip is drawn across the size it has now, when it is at [scroll] at the size it settled at. */
    private fun drawn(scroll: Scroll, focused: PagePosition): StripSpot {
        val spot = StripSpot(scroll.layout, scroll.offset, top = 0f)
        return resizing.liveViewport?.takeUnless { it.isEmpty() }?.let { resizing.spotIn(it, spot, focused) } ?: spot
    }

    /**
     * Moves the strip to [target], which becomes the Focused page at once. A newer move cancels this
     * one (telephoto runs one pan at a time) and takes over [inFlight].
     */
    private suspend fun moveTo(target: DocumentStripPosition, animationSpec: AnimationSpec<Offset>) {
        awaitHeld()
        // A zoom that just ended may still confine telephoto to one document: free it first.
        if (!telephotoBusy() && wantedPanSpan() != panSpan) {
            confinePansTo(wantedPanSpan())?.let { held = it }
            awaitHeld()
        }
        val start = currentScroll() ?: return
        flying(target) {
            setFocused(target.focused)
            holding(target) { zoomableState.panBy(Offset(start.offset - target.offset, 0f), animationSpec) }
        }
    }

    /** Runs [move], which takes the strip to [target], so that it lands there at whatever size it has by then. */
    private suspend fun flying(target: DocumentStripPosition, move: suspend () -> Unit) {
        val now = spot()
        val focus = focusPosition()
        val flight = if (now == null || focus == null) null else resizing.takeOff(now, focus, target)
        try {
            move()
        } finally {
            flight?.let { resizing.land(it, spot()) }
        }
    }

    /** Runs [move] with [target] as [inFlight], so the pans and zooms it makes don't refocus. */
    private suspend fun holding(target: DocumentStripPosition, move: suspend () -> Unit) {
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

    private fun setFocused(position: PagePosition) {
        val shape = shape ?: return
        setFocused(shape, position)
    }

    /**
     * Focuses [position]. A document that hasn't opened yet may turn out longer than its hint, so:
     * coming back to its hinted last Page from a later document stores [LAST_PAGE], which becomes
     * its real last Page once it opens; and a requested Page past its end (such as [LAST_PAGE]) is
     * kept while it still resolves to [position]. Otherwise the Page is stored as it is.
     */
    private fun setFocused(shape: StripShape, position: PagePosition) {
        val key = shape.keys.getOrNull(position.document) ?: return
        val current = focusPosition(shape)
        val hinted = !shape.opened[position.document]
        val backToEnd = hinted && current != null && current.document > position.document &&
            position.page == shape.documents[position.document].pageCount - 1
        val target = StripFocus(key, if (backToEnd) LAST_PAGE else position.page)
        val keepRequest = hinted && current == position
        if (rawFocus != target && !keepRequest) setRawFocus(target)
    }

    /**
     * Stores [focus] and reports it. A change made while the strip is measured is reported once
     * measuring is done (see [deliverFocusNotices]), so the caller never runs inside a measure pass.
     * Only that kind of change isn't the reader's: the documents or the viewport changed.
     */
    private fun setRawFocus(focus: StripFocus) {
        if (focus == focusHolder.value) return
        focusHolder.value = focus
        if (measuring) {
            pendingNotice = focus
        } else {
            deliverPendingNotice()
            report(focus)
            onMove()
        }
    }

    /** Reports the focus changes made while measuring, as they come. */
    internal suspend fun deliverFocusNotices() {
        snapshotFlow { pendingNotice }.collect { deliverPendingNotice() }
    }

    private fun deliverPendingNotice() {
        val notice = pendingNotice ?: return
        pendingNotice = null
        report(notice)
    }

    /**
     * Calls [onFocusedChange] with [focus], its Page resolved as [focused] resolves it: a requested
     * Page past the end, such as [LAST_PAGE], is reported as the last Page the strip knows of. A
     * request that turns out to be the Page last reported (a document opening with exactly its
     * hinted Page count) isn't reported again.
     */
    private fun report(focus: StripFocus) {
        val shape = shape
        val document = shape?.keys?.indexOf(focus.key) ?: -1
        val page = if (shape != null && document >= 0) {
            focus.page.coerceIn(0, shape.documents[document].pageCount - 1)
        } else {
            focus.page
        }
        val reported = StripFocus(focus.key, page)
        if (reported == lastReported) return
        lastReported = reported
        onFocusedChange(focus.key, page)
    }

    /** The Focused page in [shape], its Page clamped to its document; null when [shape] lacks it. */
    private fun focusPosition(shape: StripShape): PagePosition? {
        val raw = rawFocus
        val document = shape.keys.indexOf(raw.key).takeIf { it >= 0 } ?: return null
        return PagePosition(document, raw.page.coerceIn(0, shape.documents[document].pageCount - 1))
    }

    private fun focusPosition(): PagePosition? = shape?.let(::focusPosition)

    private fun canTurnIn(direction: TurnDirection): Boolean {
        val scroll = currentScroll()
        val position = focusPosition()
        return scroll != null && position != null && canTurn(scroll.layout, scroll.offset, position, direction)
    }

    /**
     * The strip's layout at the current zoom and its offset as drawn, or null before it is shown.
     * Right after a resize this is where the resize put the strip, ahead of telephoto.
     */
    private fun currentScroll(): Scroll? {
        val shape = shape ?: return null
        val transformation = zoomableState.contentTransformation
        // A held position is only good for the documents, viewport and zoom it was made for.
        val stillFits = held?.layout?.let { layout ->
            layout.viewport == shape.viewport && layout.documents == shape.documents && layout.gap == shape.gap &&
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

    /** The strip in [layout] at [offset]. [top] is its top edge, or null for where telephoto has it. */
    private class Scroll(val layout: DocumentStripLayout, val offset: Float, val top: Float? = null)

    /** A wanted pan span, wrapped so that "the whole strip" (a null key) is still a value. */
    private data class PanSpanRequest(val key: Any?)

    companion object {
        /**
         * A Page past any document's end: as an initial Page, it opens the document on its last Page,
         * once the strip knows how many it has.
         */
        const val LAST_PAGE: Int = Int.MAX_VALUE

        /** How long a Turn animates. */
        internal const val TURN_DURATION_MS = 250

        /** How long what's drawn eases into new pan bounds that clamp it. */
        private const val BOUNDS_EASE_MS = 150f

        private const val NANOS_PER_MS = 1_000_000f
    }
}

/**
 * The documents' shapes, their keys and the viewport, in pixels: what the strip needs to lay itself
 * out.
 *
 * @property documents each document's Page count and aspect, as the strip knows them.
 * @property keys each document's key, in the same order.
 * @property opened whether each document's shape is its real one rather than a hint.
 * @property gap the gap between documents at zoom 1, in pixels.
 * @property viewport the viewport, in pixels.
 * @property margins what each document's Pages are trimmed by, which [documents] already has; empty when none is.
 */
internal data class StripShape(
    val documents: List<StripDocumentShape>,
    val keys: List<Any>,
    val opened: List<Boolean>,
    val gap: Float,
    val viewport: Size,
    val margins: List<PageMargins> = emptyList(),
) {
    private val base by lazy { layout(zoom = 1f, viewport = viewport) }

    /** A Page of [document] at zoom 1: as large as fits whole in the viewport. */
    fun fittedPage(document: Int): Size {
        val aspect = documents[document].pageAspect
        val width = min(viewport.width, viewport.height * aspect)
        return Size(width, width / aspect)
    }

    /** The tallest fitted Page: the strip's height at zoom 1. */
    val contentHeight: Float get() = documents.indices.maxOf { fittedPage(it).height }

    /** The whole strip at zoom 1, as telephoto's content. */
    val contentSize: Size get() = Size(base.stripWidth, contentHeight)

    /** Where [document]'s Pages start at zoom 1, in content pixels: its left edge, and centred vertically. */
    fun documentOrigin(document: Int): Offset =
        Offset(base.documentStart(document), (contentHeight - fittedPage(document).height) / 2f)

    /** [document]'s span at zoom 1, in content pixels, the strip's full height. */
    fun documentSpan(document: Int): Rect =
        Rect(base.documentStart(document), 0f, base.documentEnd(document), contentHeight)

    /** Where [document]'s [page] starts at zoom 1, in content pixels. */
    fun pageStart(document: Int, page: Int): Float = base.pageStart(base.globalIndex(PagePosition(document, page)))

    /** Where [document]'s [page] ends at zoom 1: exactly where the next one starts. */
    fun pageEnd(document: Int, page: Int): Float = base.pageEnd(base.globalIndex(PagePosition(document, page)))

    fun isWide(document: Int): Boolean = base.isWide(document)

    fun marginsOf(document: Int): PageMargins = margins.getOrNull(document) ?: PageMargins.None

    fun isTrimmed(document: Int): Boolean = marginsOf(document) != PageMargins.None

    /** The last layout built at the shape's own viewport, reused while the zoom stays the same. */
    private var lastLayout: DocumentStripLayout? = null

    /**
     * The strip at [zoom] in [viewport]. The strip asks for its own viewport at the current zoom
     * every frame, so that one layout is kept rather than rebuilt.
     */
    fun layout(zoom: Float = 1f, viewport: Size = this.viewport): DocumentStripLayout {
        if (viewport != this.viewport) return DocumentStripLayout(documents, viewport.width, viewport.height, zoom, gap)
        return lastLayout?.takeIf { it.zoom == zoom }
            ?: DocumentStripLayout(documents, viewport.width, viewport.height, zoom, gap).also { lastLayout = it }
    }

    /** The same documents in [viewport]. */
    fun inViewport(viewport: Size): StripShape = if (viewport == this.viewport) this else copy(viewport = viewport)

    fun sameDocumentsAs(other: StripShape): Boolean =
        documents == other.documents && keys == other.keys && opened == other.opened && gap == other.gap &&
            margins == other.margins

    /** True when this is [other] with only its margins trimmed otherwise. */
    fun isRetrimOf(other: StripShape): Boolean = keys == other.keys && opened == other.opened &&
        margins != other.margins && documents.map { it.pageCount } == other.documents.map { it.pageCount }
}

/** Telephoto's content: the whole strip, or only [span]'s document so that it pans inside it. */
private fun contentLocation(shape: StripShape, span: Any?): ZoomableContentLocation {
    val document = span?.let { shape.keys.indexOf(it) }?.takeIf { it >= 0 }
    return if (document == null) {
        ZoomableContentLocation.unscaledAndTopLeftAligned(shape.contentSize)
    } else {
        SpanLocation(shape.documentSpan(document))
    }
}

/** A part of the content, in content pixels, as telephoto's content bounds. */
private data class SpanLocation(val bounds: Rect) : ZoomableContentLocation {
    override fun location(layoutSize: Size, direction: LayoutDirection): Rect = bounds
}

/**
 * Remembers the telephoto state a strip pans and zooms with: content drawn by the strip itself, so
 * a resize can move it in the same frame, up to [maxZoom].
 */
@Composable
internal fun rememberStripZoomableState(maxZoom: Float): ZoomableState {
    val zoomableState = rememberZoomableState(
        zoomSpec = ZoomSpec(maxZoomFactor = maxZoom),
        // The strip draws the transformation itself, so a resize can move it in the same frame.
        autoApplyTransformations = false,
        hardwareShortcutsSpec = HardwareShortcutsSpec(shortcutDetector = PageStripShortcutDetector),
    )
    return remember(zoomableState) {
        zoomableState.contentScale = ContentScale.None
        zoomableState.contentAlignment = Alignment.Center
        zoomableState
    }
}

/** Saves a [StripFocus] as its key and Page; the key must be saveable, such as a Long or a String. */
private val FocusSaver: Saver<MutableState<StripFocus>, Any> = Saver(
    save = { listOf(it.value.key, it.value.page) },
    restore = { saved ->
        val (key, page) = saved as List<*>
        mutableStateOf(StripFocus(key!!, page as Int))
    },
)

/**
 * Remembers a [DocumentStripState] that opens on [initialPage] of the document keyed [initialKey]
 * and calls [onFocusedChange] whenever the Focused page changes, whether by a Turn, a scroll, a
 * zoom, or the documents changing under it.
 *
 * The Focused page is saved with its key, so keys must be saveable: a Long, an Int or a String.
 *
 * @param initialPage the 0-based Page to open on; [DocumentStripState.LAST_PAGE] (or any Page past
 *   the end) opens on the document's last Page.
 * @param maxZoom the deepest zoom, as a multiple of the fitted size.
 */
@Composable
fun rememberDocumentStripState(
    initialKey: Any,
    initialPage: Int,
    onFocusedChange: (key: Any, page: Int) -> Unit,
    maxZoom: Float = DEFAULT_MAX_ZOOM,
): DocumentStripState {
    val focus = rememberSaveable(saver = FocusSaver) { mutableStateOf(StripFocus(initialKey, initialPage)) }
    val zoomableState = rememberStripZoomableState(maxZoom)
    val state = remember(zoomableState) { DocumentStripState(focus, zoomableState, keepsPlaceOnChange = true) }
    state.onFocusedChange = onFocusedChange
    return state
}
