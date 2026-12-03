package net.sigmabeta.sage.ui.pagestrip

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.semantics.ScrollAxisRange
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.horizontalScrollAxisRange
import androidx.compose.ui.semantics.scrollBy
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.toSize
import kotlinx.coroutines.launch
import me.saket.telephoto.zoomable.ZoomableContentLocation
import me.saket.telephoto.zoomable.zoomable
import net.sigmabeta.sage.pdf.DocumentRegionDecoder
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Every Page of a document side by side in one horizontal strip, panned and zoomed as one surface.
 *
 * - Swipes and drags scroll freely; pinch, trackpad pinch or ctrl+scroll zoom the whole strip.
 * - Left/Right and PageUp/PageDown Turn (see [PageStripState.turn]). The strip asks for keyboard
 *   focus when it is first shown.
 * - A tap calls [onTap]. The strip draws no controls of its own.
 * - Each Page is a semantics node with [pageDescription] as its content description, and its bounds
 *   follow the pan and zoom, so a test can tell which Pages are fully visible.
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
) {
    val currentOnTap by rememberUpdatedState(onTap)
    val scope = rememberCoroutineScope()
    val focusRequester = remember { FocusRequester() }
    var viewport by remember { mutableStateOf(Size.Zero) }

    val shape = decoder?.takeIf { !viewport.isEmpty() }?.let {
        StripShape(it.pageCount, it.pageAspectRatio, viewport)
    }
    val fittedPage = shape?.let(::fittedPageSize)

    LaunchedEffect(shape) {
        state.shape = shape
        if (shape == null || fittedPage == null) return@LaunchedEffect
        state.zoomableState.setContentLocation(
            ZoomableContentLocation.unscaledAndTopLeftAligned(
                Size(fittedPage.width * shape.pageCount, fittedPage.height),
            ),
        )
        state.placeFocusedPage()
    }
    LaunchedEffect(state) {
        snapshotFlow { state.zoomableState.contentTransformation }.collect { state.onScrolled() }
    }
    LaunchedEffect(Unit) { focusRequester.requestFocus() }

    Box(
        modifier
            .onSizeChanged { viewport = it.toSize() }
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
                    scope.launch { state.scrollBy(x) }
                    true
                }
            }
            .zoomable(state.zoomableState, onClick = { currentOnTap() }),
    ) {
        if (decoder != null && shape != null && fittedPage != null) {
            StripContent(state, decoder, shape.pageCount, fittedPage, pageDescription)
        }
    }
}

/** A Page's size at zoom 1: as large as fits whole in the viewport. */
private fun fittedPageSize(shape: StripShape): Size {
    val width = min(shape.viewport.width, shape.viewport.height * shape.pageAspect)
    return Size(width, width / shape.pageAspect)
}

/** The strip at its fitted size, in content coordinates; the zoomable transforms it onto the screen. */
@Composable
private fun StripContent(
    state: PageStripState,
    decoder: DocumentRegionDecoder,
    pageCount: Int,
    fittedPage: Size,
    pageDescription: (Int) -> String,
) {
    val tiles = remember(decoder) { TileCache(decoder) }
    val virtualPerContentPx = decoder.imageSize.height / fittedPage.height
    val base = remember(decoder) { baseTiles(decoder.imageSize, decoder.pageCount) }
    val wanted by remember(decoder, fittedPage) {
        derivedStateOf {
            base + sharpTiles(state, decoder, fittedPage.height, virtualPerContentPx, base.first().sampleSize)
        }
    }
    // Decodes run in this effect, so a new decoder cancels the old one's decodes.
    LaunchedEffect(tiles) {
        snapshotFlow { wanted }.collect { tiles.request(it, scope = this@LaunchedEffect) }
    }

    Layout(
        content = {
            repeat(pageCount) { page ->
                Box(Modifier.semantics { contentDescription = pageDescription(page) })
            }
        },
        modifier = Modifier.drawBehind {
            wanted.forEach { tile ->
                tiles.bitmaps[tile]?.let { drawTile(tile, it, virtualPerContentPx) }
            }
        },
    ) { measurables, constraints ->
        val pageConstraints = Constraints.fixed(
            fittedPage.width.roundToInt(),
            fittedPage.height.roundToInt(),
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
private fun sharpTiles(
    state: PageStripState,
    decoder: DocumentRegionDecoder,
    fittedHeight: Float,
    virtualPerContentPx: Float,
    baseSampleSize: Int,
): List<Tile> {
    val transformation = state.zoomableState.contentTransformation
    val viewport = state.shape?.viewport
    val scale = transformation.scale.scaleX
    val sampleSize = if (transformation.isSpecified) {
        sampleSizeFor(decoder.imageSize.height, fittedHeight, scale)
    } else {
        baseSampleSize
    }
    if (viewport == null || sampleSize >= baseSampleSize) return emptyList()
    val region = visibleRegion(viewport, scale, transformation.offset, virtualPerContentPx, decoder.imageSize)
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
