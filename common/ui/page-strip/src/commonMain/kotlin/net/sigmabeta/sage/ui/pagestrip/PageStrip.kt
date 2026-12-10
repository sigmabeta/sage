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
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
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
import androidx.compose.ui.layout.layout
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
import kotlinx.coroutines.launch
import me.saket.telephoto.zoomable.EnabledZoomGestures
import me.saket.telephoto.zoomable.zoomable
import net.sigmabeta.sage.pdf.DocumentRegionDecoder
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Every Page of a document side by side in one horizontal strip, panned and zoomed as one surface.
 *
 * - With [snapToPages] on, in a narrow viewport (a Page fills its width, as in portrait, so
 *   [PageStripLayout.isWide] is false) and unzoomed, the strip pages: it follows one finger and
 *   settles on the next Page, the previous one or back (see [pageAfterDrag]), animating as a Turn
 *   does, and focuses it. Otherwise swipes and drags scroll freely. Pinch, or the wheel with ctrl,
 *   cmd or alt, zooms the whole strip.
 * - Left/Right and PageUp/PageDown Turn (see [PageStripState.turn]). The strip asks for keyboard
 *   focus when it is first shown.
 * - A tap calls [onTap], and a double tap zooms. The strip draws no controls of its own. Controls
 *   drawn over it must consume the release of every tap they handle: the strip counts an unconsumed
 *   release towards its own tap and double tap, so two quick taps on a button would also zoom.
 * - Each Page is a semantics node with [pageDescription] as its content description, and its bounds
 *   follow the pan and zoom, so a test can tell which Pages are fully visible.
 * - When the strip's size changes, it moves where [resize] says, drawn in the frame the new size is
 *   laid out in, so an animated resize moves it smoothly. The Focused page stays.
 * - Its scroll semantics pan like a drag, or while paging Turn one Page in the sign of the scroll.
 *
 * The pixels come from [decoder], decoded tile by tile at the resolution the zoom needs over a
 * low-resolution layer of the whole strip. A null [decoder] means the document is still loading,
 * and nothing is drawn. The caller owns the decoder and closes it.
 */
@Composable
fun PageStrip(
    state: PageStripState,
    decoder: DocumentRegionDecoder?,
    onTap: () -> Unit,
    modifier: Modifier = Modifier,
    pageDescription: (Int) -> String = { "page ${it + 1}" },
    snapToPages: Boolean = true,
) {
    val currentOnTap by rememberUpdatedState(onTap)
    val scope = rememberCoroutineScope()
    val focusRequester = remember { FocusRequester() }
    SideEffect { state.snapToPages = snapToPages }
    DisposableEffect(state) { onDispose { state.onDetached() } }

    LaunchedEffect(state) {
        snapshotFlow { state.zoomableState.contentTransformation }.collect { state.onScrolled() }
    }
    LaunchedEffect(state) { state.settleHeld() }
    LaunchedEffect(Unit) { focusRequester.requestFocus() }

    Box(
        modifier
            .onPreviewKeyEvent { event ->
                val direction = event.turnDirection() ?: return@onPreviewKeyEvent false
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
            // Before zoomable, so telephoto sees each pointer event first: a pinch, a double tap or
            // a quick zoom it claims is not dragged here too.
            .pagingDrag(state, scope)
            .zoomable(
                state.zoomableState,
                gestures = if (state.isPaging) PAGING_GESTURES else EnabledZoomGestures.ZoomAndPan,
                onClick = { currentOnTap() },
            ),
    ) {
        if (decoder != null) StripContent(state, decoder, pageDescription)
    }
}

/** While paging, the strip drags itself; telephoto keeps pinch, double-tap and quick zoom. */
private val PAGING_GESTURES = EnabledZoomGestures(zoom = true, pan = false)

/**
 * The release speed past which a paging drag Turns whatever its distance: about what a pager uses.
 */
private val PAGING_FLING_VELOCITY = 400.dp

/**
 * While [PageStripState.isPaging], drags the strip horizontally 1:1 with one finger and settles it on
 * a Page on release (see [pageAfterDrag]). Other gestures are left to telephoto, and once one ends
 * the strip settles on the nearest Page (see [PageStripState.settleAfterGesture]). It also tells
 * [state] whether a pointer is down, for every gesture.
 *
 * A press that telephoto will take as the second tap of a double tap is never dragged, so double
 * tap and quick zoom work; the test mirrors telephoto's (see [isSecondTapAfter]). Past touch slop
 * the drag consumes its moves, which cancels telephoto's tap for that touch.
 */
private fun Modifier.pagingDrag(state: PageStripState, scope: CoroutineScope) = pointerInput(state) {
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
            while (event.changes.any { it.pressed }) {
                event = awaitPointerEvent()
                pointers = maxOf(pointers, event.changes.size)
            }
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
        (up.position - down.position).getDistance() <= viewConfiguration.touchSlop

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
    state: PageStripState,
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
 * The strip at its fitted size, in content coordinates, transformed onto the screen by the strip's
 * pan and zoom. Measuring it reports the viewport to [state], so a resize is placed in the frame it
 * is laid out in.
 */
@Composable
private fun StripContent(
    state: PageStripState,
    decoder: DocumentRegionDecoder,
    pageDescription: (Int) -> String,
) {
    val tiles = remember(decoder) { TileCache(decoder) }
    val base = remember(decoder) { baseTiles(decoder.imageSize, decoder.pageCount) }
    val wanted by remember(decoder) {
        derivedStateOf { base + sharpTiles(state, decoder, base.first().sampleSize) }
    }
    // Decodes run in this effect, so a new decoder cancels the old one's decodes.
    LaunchedEffect(tiles) {
        snapshotFlow { wanted }.collect { tiles.request(it, scope = this@LaunchedEffect) }
    }

    Layout(
        content = {
            repeat(decoder.pageCount) { page ->
                Box(Modifier.semantics { contentDescription = pageDescription(page) })
            }
        },
        modifier = Modifier
            .layout { measurable, constraints ->
                val placeable = measurable.measure(constraints)
                layout(placeable.width, placeable.height) {
                    placeable.placeWithLayer(0, 0) { state.applyTransformation(this) }
                }
            }
            .drawBehind {
                val fittedPage = state.shape?.fittedPage ?: return@drawBehind
                val virtualPerContentPx = decoder.imageSize.height / fittedPage.height
                wanted.forEach { tile ->
                    tiles.bitmaps[tile]?.let { drawTile(tile, it, virtualPerContentPx) }
                }
            },
    ) { measurables, constraints ->
        val viewport = Size(constraints.maxWidth.toFloat(), constraints.maxHeight.toFloat())
        val shape = StripShape(decoder.pageCount, decoder.pageAspectRatio, viewport)
        // A lookahead pass measures a size the strip may never reach.
        if (!viewport.isEmpty() && !isLookingAhead) state.onMeasured(shape)
        val fittedPage = shape.fittedPage
        val pageConstraints = Constraints.fixed(
            fittedPage.width.roundToInt().coerceAtLeast(0),
            fittedPage.height.roundToInt().coerceAtLeast(0),
        )
        val placeables = measurables.map { it.measure(pageConstraints) }
        layout(constraints.maxWidth, constraints.maxHeight) {
            placeables.forEachIndexed { page, placeable ->
                placeable.place((page * fittedPage.width).roundToInt(), 0)
            }
        }
    }
}

/** The tiles that sharpen the visible part of the strip, or none when the base layer is sharp enough. */
private fun sharpTiles(state: PageStripState, decoder: DocumentRegionDecoder, baseSampleSize: Int): List<Tile> {
    val transformation = state.zoomableState.contentTransformation
    val shape = state.shape
    val scale = transformation.scale.scaleX
    val sampleSize = if (shape != null && transformation.isSpecified) {
        sampleSizeFor(decoder.imageSize.height, shape.fittedPage.height, scale)
    } else {
        baseSampleSize
    }
    if (shape == null || sampleSize >= baseSampleSize) return emptyList()
    val fittedHeight = shape.fittedPage.height
    val virtualPerContentPx = decoder.imageSize.height / fittedHeight
    val region = visibleRegion(shape.viewport, scale, state.drawnOffset, virtualPerContentPx, decoder.imageSize)
    return tilesCovering(region, sampleSize, decoder.imageSize, margin = TILE_SIZE * sampleSize / MARGIN_DIVISOR)
}

/** A quarter of a tile beyond each edge of the viewport is decoded ahead of a pan. */
private const val MARGIN_DIVISOR = 4

private fun DrawScope.drawTile(tile: Tile, bitmap: ImageBitmap, virtualPerContentPx: Float) {
    val left = (tile.region.left / virtualPerContentPx).roundToInt()
    val top = (tile.region.top / virtualPerContentPx).roundToInt()
    val right = (tile.region.right / virtualPerContentPx).roundToInt()
    val bottom = (tile.region.bottom / virtualPerContentPx).roundToInt()
    drawImage(
        image = bitmap,
        dstOffset = IntOffset(left, top),
        dstSize = IntSize(right - left, bottom - top),
    )
}

private fun KeyEvent.turnDirection(): TurnDirection? = when (key) {
    Key.DirectionRight, Key.PageDown -> TurnDirection.FORWARD
    Key.DirectionLeft, Key.PageUp -> TurnDirection.BACKWARD
    else -> null
}
