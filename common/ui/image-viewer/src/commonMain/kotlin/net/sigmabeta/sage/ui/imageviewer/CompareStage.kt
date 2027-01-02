package net.sigmabeta.sage.ui.imageviewer

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsPropertyReceiver
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.sp
import net.sigmabeta.sage.ui.Icon
import net.sigmabeta.sage.ui.composables.subs.CrossfadeImage
import net.sigmabeta.sage.ui.composables.subs.LocalForceFakeImages
import kotlin.math.roundToInt

/** The test tag of the images' surface, which takes the taps, the drags and the keyboard focus. */
const val IMAGE_COMPARE_STAGE_TAG = "sage.imageCompare.stage"

/** The test tag of the placeholder of an image that is still loading. */
const val IMAGE_COMPARE_LOADING_TAG = "sage.imageCompare.loading"

/** The current comparison and its neighbours, each on its own ground, and everything the reader does to them. */
@Composable
internal fun CompareStage(
    state: ImageCompareState,
    text: ImageCompareText,
    focus: FocusRequester,
    onRetry: (key: Any) -> Unit,
    modifier: Modifier,
) {
    val density = LocalDensity.current
    BoxWithConstraints(
        modifier
            .fillMaxSize()
            .clipToBounds()
            .testTag(IMAGE_COMPARE_STAGE_TAG)
            .semantics { describe(state, text) }
            .focusRequester(focus)
            .onFocusChanged { state.hasFocus = it.isFocused }
            .focusable()
            .compareGestures(state),
    ) {
        val stage = StageSize(
            size = Size(constraints.maxWidth.toFloat(), constraints.maxHeight.toFloat()),
            density = density.density,
            nameHeight = with(density) { NAME_HEIGHT.toPx() },
        )
        // Not in an effect: what is drawn in this composition reads it.
        if (state.stage != stage) state.stage = stage

        val current = state.currentIndex
        val pages = (current - 1..current + 1).filter { it in state.items.indices }
        val areFake = LocalInspectionMode.current || LocalForceFakeImages.current
        if (state.images.areFake != areFake) state.images.areFake = areFake
        if (!areFake) state.images.Load(pages.map { state.items[it] })
        // No condition in here: only as the loop's own content does a page move with its key.
        for (index in pages) {
            val item = state.items[index]
            key(item.key) { ComparePage(state, item, side = index - current, text, onRetry) }
        }
    }
}

private fun SemanticsPropertyReceiver.describe(state: ImageCompareState, text: ImageCompareText) {
    val item = state.currentItem ?: return
    val shown = state.shown
    role = Role.Image
    contentDescription = item.image(shown)?.description ?: item.description
    if (item.isOfTwo) {
        val showsBefore = shown == CompareShow.AFTER || (shown == CompareShow.BOTH && state.goesBackToBefore)
        onClick(label = if (showsBefore) text.showBefore else text.showAfter) { state.flip().let { true } }
    }
    customActions = listOfNotNull(
        CustomAccessibilityAction(text.next) { state.goForward().let { true } }.takeIf { state.canGoForward },
        CustomAccessibilityAction(text.previous) { state.goBack().let { true } }.takeIf { state.canGoBack },
    )
}

/** One comparison on its ground, as large as the stage. [side] is -1 before the current one, and 1 after it. */
@Composable
private fun ComparePage(
    state: ImageCompareState,
    item: ImageComparison,
    side: Int,
    text: ImageCompareText,
    onRetry: (key: Any) -> Unit,
) {
    Box(
        Modifier
            .fillMaxSize()
            .offset {
                val width = state.stage?.size?.width ?: 0f
                IntOffset((state.moved + side * width).roundToInt(), 0)
            }
            .clipToBounds()
            .background(item.colorScheme.surfaceContainerHighest)
            // A neighbour is only there to be ready: neither a screen reader nor Tab goes to it.
            .then(if (side == 0) Modifier else Modifier.clearAndSetSemantics {}),
    ) {
        if (state.shownOf(item) == CompareShow.BOTH) Names(state, item, text)
        for (pane in state.panesOf(item)) {
            key(pane.side) {
                Box(Modifier.atPlace({ pane.area.topLeft }, { pane.area.size }).clipToBounds()) {
                    PaneContent(state, item, pane.side, isCurrent = side == 0, text) {
                        state.images.retry(item, pane.side)
                        onRetry(item.key)
                    }
                }
            }
        }
    }
}

/** The name above each of two images, and the line between them when they are side by side. */
@Composable
private fun Names(state: ImageCompareState, item: ImageComparison, text: ImageCompareText) {
    val panes = state.bothPanesOf(item)
    val height = panes.before.top
    Name(text.before, panes.before, height)
    Name(text.after, panes.after, height)
    if (panes.isSideBySide) {
        val lineColor = MaterialTheme.colorScheme.outline
        Canvas(Modifier.fillMaxSize()) {
            drawRect(lineColor, Offset(panes.before.right, 0f), Size(lineWidth(density), size.height))
        }
    }
}

@Composable
private fun Name(name: String, pane: Rect, height: Float) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .atPlace({ Offset(pane.left, pane.top - height) }, { Size(pane.width, height) })
            .background(MaterialTheme.colorScheme.surfaceContainer),
    ) {
        Text(
            text = name,
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            // The image says which it is.
            modifier = Modifier.semantics { hideFromAccessibility() },
        )
    }
}

/** One image in its pane: drawn with what marks it, or what stands in for it. */
@Composable
private fun PaneContent(
    state: ImageCompareState,
    item: ImageComparison,
    side: CompareShow,
    isCurrent: Boolean,
    text: ImageCompareText,
    onRetry: () -> Unit,
) {
    val compared = item.image(side) ?: return
    val atPlace = Modifier.atPlace({ state.offsetOf(item) }, { state.pixelsOf(item, compared) })
    if (state.images.areFake) {
        CrossfadeImage(
            sourceInfo = compared.source,
            imagePlaceholder = Icon.Warning,
            contentDescription = null,
            modifier = atPlace,
            forceGenBitmap = true,
        )
        CompareCanvas(state, item, compared, image = null)
    } else {
        when (val image = state.images.of(item, side)) {
            is ViewerImage.Loaded -> CompareCanvas(state, item, compared, image.image)

            // Never a smaller copy that the loader may have: a blur would look like a change.
            is ViewerImage.Loading -> LoadingImage(item.colorScheme, atPlace.testTag(IMAGE_COMPARE_LOADING_TAG))

            is ViewerImage.Failed -> FailedImage(item.colorScheme, text.failed, text.retry, isCurrent, onRetry)
        }
    }
}

@Composable
private fun CompareCanvas(
    state: ImageCompareState,
    item: ImageComparison,
    compared: ComparedImage,
    image: DrawnImage?,
) {
    Canvas(Modifier.fillMaxSize()) {
        val view = state.viewOf(item)
        val zoom = state.zoomOf(item)
        val topLeft = view.offsetOf(zoom)
        val scale = view.scaleOf(zoom)
        val drawn = Rect(topLeft, view.pixels(compared.size, scale))
        if (image != null) {
            val isSharp = isSharp(scale, state.images.pixelsPerDp(item), view.density)
            drawViewerImage(image, drawn.topLeft, drawn.size, isSharp)
        }
        drawEdge(drawn, item.colorScheme.outlineVariant)
        if (state.isHighlightOn && item.isOfTwo) {
            drawHighlight(
                areas = item.changedAreas.map { it.placedAt(topLeft, scale * view.density) },
                image = Rect(topLeft, view.pixels(view.image, scale)),
                colors = item.colorScheme,
            )
        }
    }
}

/** The name's height at the normal size of the text, with which it grows. */
private val NAME_HEIGHT = 32.sp
