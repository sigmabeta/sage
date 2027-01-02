package net.sigmabeta.sage.ui.pagestrip

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitHorizontalTouchSlopOrCancellation
import androidx.compose.foundation.gestures.horizontalDrag
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.AwaitPointerEventScope
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.input.pointer.util.addPointerInputChange
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.Placeable
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.layoutId
import androidx.compose.ui.semantics.ScrollAxisRange
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.horizontalScrollAxisRange
import androidx.compose.ui.semantics.scrollBy
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.toSize
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import me.saket.telephoto.zoomable.EnabledZoomGestures
import me.saket.telephoto.zoomable.zoomable
import net.sigmabeta.sage.pdf.DocumentRegionDecoder
import net.sigmabeta.sage.ui.keyboardfocus.pedalKey
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * The strip's frame, shared by [PageStrip] and [DocumentStrip]: keys, the scroll semantics, the
 * paging drag and telephoto's pan and zoom around [content], which is the strip at its fitted size.
 */
@Composable
internal fun StripFrame(
    state: DocumentStripState,
    onTap: () -> Unit,
    onMove: () -> Unit,
    modifier: Modifier,
    snapToPages: Boolean,
    content: @Composable () -> Unit,
) {
    val currentOnTap by rememberUpdatedState(onTap)
    val scope = rememberCoroutineScope()
    val focusRequester = remember { FocusRequester() }
    SideEffect {
        state.snapToPages = snapToPages
        state.onMove = onMove
    }
    DisposableEffect(state) { onDispose { state.onDetached() } }

    LaunchedEffect(state) {
        snapshotFlow { state.zoomableState.contentTransformation }.collect { state.onScrolled() }
    }
    LaunchedEffect(state) { state.settleHeld() }
    LaunchedEffect(state) { state.deliverFocusNotices() }
    LaunchedEffect(state) { state.applyPanBounds() }
    LaunchedEffect(state) { state.settleSize() }
    LaunchedEffect(state) { state.settleOnPageWhenResized() }
    LaunchedEffect(Unit) { focusRequester.requestFocus() }

    Box(
        modifier
            .onPreviewKeyEvent { event ->
                val direction = pedalKey(event.key)?.turnDirection ?: return@onPreviewKeyEvent false
                if (event.type == KeyEventType.KeyDown) scope.launch { state.turn(direction) }
                true
            }
            .focusRequester(focusRequester)
            // Announced as a horizontal scroller, so accessibility services and UI automation see one.
            .semantics {
                horizontalScrollAxisRange = ScrollAxisRange(
                    value = { state.scrollOffset },
                    maxValue = { state.maxScrollOffset },
                )
                scrollBy { x, _ ->
                    scope.launch {
                        when {
                            !state.isPaging -> state.scrollBy(x)
                            x > 0f -> state.turn(TurnDirection.FORWARD)
                            x < 0f -> state.turn(TurnDirection.BACKWARD)
                        }
                    }
                    true
                }
            }
            .settledSize(state)
            // Before zoomable, so telephoto sees each pointer event first: a pinch, a double tap or
            // a quick zoom it claims is not dragged here too.
            .pagingDrag(state, scope)
            .zoomable(
                state.zoomableState,
                gestures = if (state.isPaging) PAGING_GESTURES else EnabledZoomGestures.ZoomAndPan,
                onClick = { currentOnTap() },
            )
            .liveSize(state),
    ) {
        content()
    }
}

/**
 * While the strip's size changes, lays out what follows, up to [liveSize], at the size it last settled at:
 * telephoto would cancel its gestures and animations at each change (see [StripResize]). That is stretched to the
 * size the strip has, in each direction by itself, so that it gets every pointer on the strip. The strip is moved
 * by as much as the pointers were on screen (see [ResizeOrigin.moved]). What is inside [liveSize] is laid out at
 * the size it has, and [Transformed] undoes the stretch.
 */
private fun Modifier.settledSize(state: DocumentStripState) = layout { measurable, constraints ->
    val live = IntSize(constraints.maxWidth, constraints.maxHeight)
    // A lookahead pass measures a size the strip may never reach.
    val settled = if (isLookingAhead) state.resizing.settled ?: live else state.onSized(live)
    // Both sizes, for liveSize to take the other one.
    val placeable = measurable.measure(
        Constraints(
            minWidth = minOf(live.width, settled.width),
            maxWidth = maxOf(live.width, settled.width),
            minHeight = minOf(live.height, settled.height),
            maxHeight = maxOf(live.height, settled.height),
        ),
    )
    layout(live.width, live.height) {
        if (live == settled) {
            placeable.place(0, 0)
        } else {
            placeable.placeWithLayer(0, 0) {
                scaleX = live.width / settled.width.toFloat()
                scaleY = live.height / settled.height.toFloat()
                transformOrigin = TransformOrigin(0f, 0f)
            }
        }
    }
}

/** See [settledSize]. */
private fun Modifier.liveSize(state: DocumentStripState) = layout { measurable, constraints ->
    val settled = state.resizing.settled ?: IntSize(constraints.maxWidth, constraints.maxHeight)
    val live = IntSize(
        width = if (constraints.maxWidth == settled.width) constraints.minWidth else constraints.maxWidth,
        height = if (constraints.maxHeight == settled.height) constraints.minHeight else constraints.maxHeight,
    )
    val placeable = measurable.measure(Constraints.fixed(live.width, live.height))
    layout(settled.width, settled.height) { placeable.place(0, 0) }
}

/** While paging, the strip drags itself; telephoto keeps pinch, double-tap and quick zoom. */
private val PAGING_GESTURES = EnabledZoomGestures(zoom = true, pan = false)

/**
 * The release speed past which a paging drag Turns whatever its distance: about what a pager uses.
 */
private val PAGING_FLING_VELOCITY = 400.dp

/**
 * While [DocumentStripState.isPaging], drags the strip horizontally 1:1 with one finger and settles
 * it on a Page on release (see [pageAfterDrag]). Other gestures are left to telephoto, and once one
 * ends the strip settles on the nearest Page (see [DocumentStripState.settleAfterGesture]). It also
 * tells [state] when each press starts and ends, for every gesture, so the strip doesn't settle at a
 * new size under it, and when a gesture that moved ends ([DocumentStripState.onMove]). Whether a
 * gesture pages is decided when it starts.
 *
 * A press that telephoto will take as the second tap of a double tap is never dragged, so double
 * tap and quick zoom work; the test mirrors telephoto's (see [isSecondTapAfter]). Past touch slop
 * the drag consumes its moves, which cancels telephoto's tap for that touch.
 */
private fun Modifier.pagingDrag(state: DocumentStripState, scope: CoroutineScope) = pointerInput(state) {
    var lastTap: TapUp? = null
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false)
        state.pointerDown = true
        try {
            val canDrag = state.isPaging && lastTap?.let { isSecondTapAfter(it, down) } != true
            lastTap = null
            // A press stops a settle where it is, as it would stop a pager's scroll.
            val caught = canDrag && state.catchSettle(scope)
            val dragged = canDrag && dragPage(state, scope, down, caught)
            if (caught && !dragged) state.endDrag(scope, velocity = 0f, PAGING_FLING_VELOCITY.toPx())
            // Wait out the rest of the gesture, which telephoto may own, until every pointer is up.
            var event = currentEvent
            var pointers = event.changes.size
            var moved = dragged
            while (event.changes.any { it.pressed }) {
                event = awaitPointerEvent()
                pointers = maxOf(pointers, event.changes.size)
                moved = moved || event.changes.any { !isNear(down, it) }
            }
            if (moved) state.onMove()
            state.pointerDown = false
            if (!dragged) {
                lastTap = event.changes.singleOrNull()?.takeIf { pointers == 1 && isTap(down, it) }?.let {
                    TapUp(it.position, it.uptimeMillis)
                }
                scope.launch { state.settleAfterGesture() }
            }
        } finally {
            state.pointerDown = false
        }
    }
}

/** Where and when a tap that could start a double tap was released. */
private class TapUp(val position: Offset, val uptimeMillis: Long)

/**
 * True when the pointer that went [down] and came [up] made a tap: released before a long press,
 * never past touch slop from where it went down.
 */
private fun PointerInputScope.isTap(down: PointerInputChange, up: PointerInputChange): Boolean =
    !up.pressed &&
        up.uptimeMillis - down.uptimeMillis < viewConfiguration.longPressTimeoutMillis &&
        isNear(down, up)

/** True when [change] is within touch slop of where the pointer went [down]. */
private fun PointerInputScope.isNear(down: PointerInputChange, change: PointerInputChange): Boolean =
    (change.position - down.position).getDistance() <= viewConfiguration.touchSlop

/**
 * True when [down] is the second tap of a double tap after [tap], as telephoto decides it: within
 * the double-tap timeout but not before its minimum time, and within a touch target of the first.
 */
private fun PointerInputScope.isSecondTapAfter(tap: TapUp, down: PointerInputChange): Boolean {
    val elapsed = down.uptimeMillis - tap.uptimeMillis
    val reach = viewConfiguration.minimumTouchTargetSize.toSize()
    val distance = down.position - tap.position
    return elapsed in viewConfiguration.doubleTapMinTimeMillis until viewConfiguration.doubleTapTimeoutMillis &&
        abs(distance.x) < reach.width && abs(distance.y) < reach.height
}

/**
 * Drags the strip with the pointer that went [down], once past touch slop; false if it never got
 * there. [caught] means a settle was caught by the press, and the drag carries on from it; if the
 * press never gets past touch slop, the caller ends that drag. If the gesture is cancelled (the
 * strip leaves the screen), the drag, caught or not, ends where it is.
 */
private suspend fun AwaitPointerEventScope.dragPage(
    state: DocumentStripState,
    scope: CoroutineScope,
    down: PointerInputChange,
    caught: Boolean,
): Boolean {
    var finished = false
    try {
        val velocity = VelocityTracker().apply { addPointerInputChange(down) }
        var overSlop = 0f
        val start = awaitHorizontalTouchSlopOrCancellation(down.id) { change, over ->
            change.consume()
            overSlop = over
        }?.takeIf { caught || state.startDrag(scope) }
        if (start == null) {
            finished = true
            return false
        }
        velocity.addPointerInputChange(start)
        state.dragBy(overSlop)
        val completed = horizontalDrag(start.id) { change ->
            velocity.addPointerInputChange(change)
            state.dragBy(change.positionChange().x)
            change.consume()
        }
        val releaseVelocity = if (completed) velocity.calculateVelocity().x else 0f
        state.endDrag(scope, releaseVelocity, PAGING_FLING_VELOCITY.toPx())
        finished = true
        return true
    } finally {
        // Cancelled before the drag could end: nothing settles it, so it must not stay dragging.
        if (!finished) state.cancelDrag()
    }
}

/**
 * One open document's tiles: a base layer of its Pages and, when zoomed past it, sharper tiles of
 * its visible part, decoded from [decoder] into [cache].
 */
internal class DocumentTiles(state: DocumentStripState, val key: Any, val decoder: DocumentRegionDecoder) {
    val cache = TileCache(decoder, state.tileWork)

    private val base = baseTiles(decoder.imageSize, decoder.pageCount)

    /** The tiles to draw now. */
    val wanted: List<Tile> by derivedStateOf { base + sharpTiles(state, key, decoder, base.first().sampleSize) }

    /** The tiles to draw, each over those before it: those being replaced are between the base layer and the new. */
    val drawn: List<Tile> by derivedStateOf {
        val current = wanted.toSet()
        val replaced = cache.bitmaps.keys.filter { it !in current }.sortedByDescending { it.sampleSize }
        base + replaced + wanted.drop(base.size)
    }

    /**
     * Decodes the wanted tiles as they change, until cancelled, and runs [search] once, from when [isSearchWanted].
     * All of it runs in this call's scope, so it returns (by throwing the cancellation) only once every decode has
     * finished.
     */
    suspend fun decodeUntilCancelled(
        isSearchWanted: () -> Boolean = { false },
        search: suspend () -> Unit = {},
    ): Nothing = coroutineScope {
        var hasSearched = false
        snapshotFlow { wanted to isSearchWanted() }.collect { (tiles, startSearch) ->
            cache.request(tiles, scope = this)
            if (startSearch && !hasSearched) {
                hasSearched = true
                launch { search() }
            }
        }
        awaitCancellation()
    }
}

/** What a document's place in the strip shows. */
internal sealed interface StripSlot {
    val key: Any

    /** An open document: its Pages' tiles and semantics. */
    class Drawn(val tiles: DocumentTiles) : StripSlot {
        override val key: Any get() = tiles.key
    }

    /** A document still opening or that failed to: the caller's placeholder, sized to its place. */
    class Waiting(override val key: Any, val state: DecoderState) : StripSlot
}

private data class PageId(val key: Any, val page: Int)

private data class PlaceholderId(val key: Any)

/**
 * The strip at its fitted size, in content coordinates, transformed onto the screen by the strip's
 * pan and zoom. Measuring it reports the viewport the strip settled at, through [shapeFor], to [state],
 * and lays out the Pages for the size the strip has now. Each Page is centred vertically in the strip's
 * height.
 */
@Composable
internal fun StripContent(
    state: DocumentStripState,
    slots: List<StripSlot>,
    shapeFor: (viewport: Size) -> StripShape,
    pageDescription: (key: Any, page: Int) -> String,
    placeholder: @Composable (key: Any, state: DecoderState) -> Unit = { _, _ -> },
) = Transformed(state) {
    Layout(
        content = {
            slots.forEach { slot ->
                when (slot) {
                    is StripSlot.Drawn -> repeat(slot.tiles.decoder.pageCount) { page ->
                        Box(
                            Modifier
                                .layoutId(PageId(slot.key, page))
                                .semantics { contentDescription = pageDescription(slot.key, page) },
                        )
                    }

                    is StripSlot.Waiting -> Box(Modifier.layoutId(PlaceholderId(slot.key))) {
                        placeholder(slot.key, slot.state)
                    }
                }
            }
        },
        modifier = Modifier.drawBehind {
            val shape = state.shape?.inViewport(size) ?: return@drawBehind
            // Tiles are snapped to screen pixels through the transformation drawn now.
            val transformation = state.zoomableState.contentTransformation
            val scale = transformation.scale.scaleX.takeIf { transformation.isSpecified && it > 0f } ?: 1f
            val translation = if (transformation.isSpecified) state.drawnOffsetIn(size) else Offset.Zero
            slots.forEach { slot ->
                if (slot is StripSlot.Drawn) drawDocument(shape, slot.tiles, scale, translation)
            }
        },
    ) { measurables, constraints ->
        val viewport = Size(constraints.maxWidth.toFloat(), constraints.maxHeight.toFloat())
        val settled = state.resizing.settled?.toSize() ?: viewport
        val settledShape = shapeFor(settled)
        // A lookahead pass measures a size the strip may never reach.
        if (!settled.isEmpty() && !isLookingAhead) state.onMeasured(settledShape)
        val shape = settledShape.inViewport(viewport)
        val placed = measurables.map { measurable ->
            if (viewport.isEmpty()) return@map measurable.measure(Constraints.fixed(0, 0)) to IntOffset.Zero
            when (val id = measurable.layoutId) {
                is PageId -> pagePlacement(shape, id, measurable::measure)
                is PlaceholderId -> placeholderPlacement(shape, id, measurable::measure)
                else -> null
            }
        }
        layout(constraints.maxWidth, constraints.maxHeight) {
            state.onPagesPlaced()
            placed.forEach { it?.let { (placeable, position) -> placeable.place(position) } }
        }
    }
}

/**
 * Draws [content], the strip's Pages, moved and scaled by the strip's pan and zoom. It is a layout node of its own
 * so that a pan places only this one again, and not every Page of a long document.
 */
@Composable
private fun Transformed(state: DocumentStripState, content: @Composable () -> Unit) {
    Layout(content) { measurables, constraints ->
        val placeable = measurables.single().measure(constraints)
        layout(placeable.width, placeable.height) {
            // Read here, not in the layer block. Every layer's block fills in the same scope object, and
            // reading a stale derived state in one (telephoto's transformation is one) can run another
            // layer's block half-way, leaving that layer's alpha or clip on this one.
            val scale = state.zoomableState.contentTransformation.scale
            val live = Size(placeable.width.toFloat(), placeable.height.toFloat())
            val offset = state.drawnOffsetIn(live)
            // The other way round than settledSize, which this is in.
            val settled = state.resizing.settled?.toSize()?.takeUnless { it.isEmpty() || live.isEmpty() } ?: live
            val across = if (settled.width == live.width) 1f else settled.width / live.width
            val down = if (settled.height == live.height) 1f else settled.height / live.height
            placeable.placeWithLayer(0, 0) {
                scaleX = scale.scaleX * across
                scaleY = scale.scaleY * down
                translationX = offset.x * across
                translationY = offset.y * down
                transformOrigin = TransformOrigin(0f, 0f)
            }
        }
    }
}

/** A Page's semantics node, the Page's fitted size, at its place in the strip; null if the strip lacks it. */
private fun pagePlacement(
    shape: StripShape,
    id: PageId,
    measure: (Constraints) -> Placeable,
): Pair<Placeable, IntOffset>? {
    val document = shape.keys.indexOf(id.key).takeIf { it >= 0 && id.page < shape.documents[it].pageCount }
        ?: return null
    val fittedPage = shape.fittedPage(document)
    val placeable = measure(
        Constraints.fixed(
            fittedPage.width.roundToInt().coerceAtLeast(0),
            fittedPage.height.roundToInt().coerceAtLeast(0),
        ),
    )
    val x = shape.pageStart(document, id.page).roundToInt()
    val y = shape.documentOrigin(document).y.roundToInt()
    return placeable to IntOffset(x, y)
}

/** A placeholder over its document's whole place in the strip; null if the strip lacks it. */
private fun placeholderPlacement(
    shape: StripShape,
    id: PlaceholderId,
    measure: (Constraints) -> Placeable,
): Pair<Placeable, IntOffset>? {
    val document = shape.keys.indexOf(id.key).takeIf { it >= 0 } ?: return null
    val span = shape.documentSpan(document)
    val height = shape.fittedPage(document).height
    val placeable = measure(
        Constraints.fixed(span.width.roundToInt().coerceAtLeast(0), height.roundToInt().coerceAtLeast(0)),
    )
    val origin = shape.documentOrigin(document)
    return placeable to IntOffset(origin.x.roundToInt(), origin.y.roundToInt())
}

/**
 * Draws [tiles]' decoded tiles where [shape] puts their document, each snapped to whole screen pixels
 * under [scale] and [translation] (see [tileDestination]).
 */
private fun DrawScope.drawDocument(shape: StripShape, tiles: DocumentTiles, scale: Float, translation: Offset) {
    val document = shape.keys.indexOf(tiles.key).takeIf { it >= 0 } ?: return
    if (shape.isTrimmed(document)) {
        drawTrimmed(TrimmedPages(shape, document, tiles.decoder.imageSize), tiles, scale, translation)
        return
    }
    val virtualPerContentPx = tiles.decoder.imageSize.height / shape.fittedPage(document).height
    val origin = shape.documentOrigin(document)
    tiles.drawn.forEach { tile ->
        tiles.cache.bitmaps[tile]?.let { bitmap ->
            drawTile(bitmap, tileDestination(tile.region, origin, virtualPerContentPx, scale, translation))
        }
    }
}

/**
 * The tiles that sharpen the visible part of document [key], or none when the base layer is sharp
 * enough or the document is off screen.
 */
private fun sharpTiles(
    state: DocumentStripState,
    key: Any,
    decoder: DocumentRegionDecoder,
    baseSampleSize: Int,
): List<Tile> {
    val transformation = state.zoomableState.contentTransformation
    val shape = state.shape
    val document = shape?.keys?.indexOf(key) ?: -1
    val scale = transformation.scale.scaleX
    val fittedHeight = if (shape != null && document >= 0) shape.fittedPage(document).height else 0f
    val sampleSize = if (shape != null && fittedHeight > 0f && transformation.isSpecified) {
        val keptHeight = decoder.imageSize.height * shape.marginsOf(document).keptHeight
        sampleSizeFor(keptHeight.toInt(), fittedHeight, scale)
    } else {
        baseSampleSize
    }
    if (shape == null || sampleSize >= baseSampleSize) return emptyList()
    val margin = TILE_SIZE * sampleSize / MARGIN_DIVISOR
    return if (shape.isTrimmed(document)) {
        val pages = TrimmedPages(shape, document, decoder.imageSize)
        tilesCovering(pages, shape.viewport, sampleSize, decoder.imageSize, margin, scale, state.drawnOffset)
    } else {
        val virtualPerContentPx = decoder.imageSize.height / fittedHeight
        // The document's image starts at its origin in the strip.
        val offset = state.drawnOffset + shape.documentOrigin(document) * scale
        val region = visibleRegion(shape.viewport, scale, offset, virtualPerContentPx, decoder.imageSize)
        tilesCovering(region, sampleSize, decoder.imageSize, margin)
    }
}

/** A quarter of a tile beyond each edge of the viewport is decoded ahead of a pan. */
private const val MARGIN_DIVISOR = 4

/** Draws [bitmap] stretched over [destination], in content pixels, which needn't be whole. */
internal fun DrawScope.drawTile(bitmap: ImageBitmap, destination: Rect) {
    if (destination.width <= 0f || destination.height <= 0f) return
    withTransform({
        translate(destination.left, destination.top)
        scale(destination.width / bitmap.width, destination.height / bitmap.height, pivot = Offset.Zero)
    }) {
        drawImage(bitmap)
    }
}
