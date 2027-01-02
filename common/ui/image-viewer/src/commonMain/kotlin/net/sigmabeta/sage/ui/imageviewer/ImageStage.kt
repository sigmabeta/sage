package net.sigmabeta.sage.ui.imageviewer

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.rememberScrollable2DState
import androidx.compose.foundation.gestures.scrollable2D
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.material3.Button
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.ScrollAxisRange
import androidx.compose.ui.semantics.SemanticsPropertyReceiver
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.scrollBy
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.verticalScrollAxisRange
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntOffset
import net.sigmabeta.sage.components.ErrorStateListModel
import net.sigmabeta.sage.ui.Icon
import net.sigmabeta.sage.ui.composables.EmptyListIndicator
import net.sigmabeta.sage.ui.composables.subs.CrossfadeImage
import net.sigmabeta.sage.ui.composables.subs.ElevatedRoundRect
import net.sigmabeta.sage.ui.composables.subs.Flasher
import net.sigmabeta.sage.ui.composables.subs.LocalForceFakeImages
import kotlin.math.roundToInt

/** The test tag of the images' surface, which takes the taps, the drags and the keyboard focus. */
const val IMAGE_VIEWER_STAGE_TAG = "sage.imageViewer.stage"

/** The current image and its neighbours, each on its own ground, and everything the reader does to them. */
@Composable
internal fun ImageStage(
    state: ImageViewerState,
    text: ImageViewerText,
    focus: FocusRequester,
    onToggle: () -> Unit,
    onRetry: (key: Any) -> Unit,
) {
    val items = state.frame?.items.orEmpty()
    val current = state.currentIndex
    val pages = (current - 1..current + 1).filter { it in items.indices }
    // The wheel and the trackpad, by each platform's own rules. The gestures inside take every drag first.
    val scrollable = rememberScrollable2DState { delta -> state.panBy(delta) }
    Box(
        Modifier
            .fillMaxSize()
            .clipToBounds()
            .background(MaterialTheme.colorScheme.surfaceContainerHighest)
            .testTag(IMAGE_VIEWER_STAGE_TAG)
            .semantics { describe(state, text, onToggle) }
            .focusRequester(focus)
            .focusable()
            .scrollable2D(scrollable)
            .viewerGestures(state, onToggle),
    ) {
        // No condition in here: only as the loop's own content does a page move with its key, and keep its image.
        for (index in pages) {
            val item = items[index]
            key(item.key) {
                ImagePage(state, item, side = index - current, text, onRetry)
            }
        }
    }
}

private fun SemanticsPropertyReceiver.describe(state: ImageViewerState, text: ImageViewerText, onToggle: () -> Unit) {
    val item = state.currentItem ?: return
    val toggleLabel = if (state.barsVisible) text.hideControls else text.showControls
    val toggle = {
        onToggle()
        true
    }
    role = Role.Image
    contentDescription = item.description
    if (item.stateDescription.isNotEmpty()) stateDescription = item.stateDescription
    // Moving to another image is announced.
    liveRegion = LiveRegionMode.Polite
    onClick(label = toggleLabel, action = toggle)
    customActions = listOfNotNull(
        CustomAccessibilityAction(text.next) { state.goForward().let { true } }.takeIf { state.canGoForward },
        CustomAccessibilityAction(text.previous) { state.goBack().let { true } }.takeIf { state.canGoBack },
        CustomAccessibilityAction(toggleLabel, toggle),
    )
    if (state.placeOf(item).end.y < 0f) {
        verticalScrollAxisRange = ScrollAxisRange(
            value = { -state.offsetOf(item).y },
            maxValue = { -state.placeOf(item).end.y },
        )
        scrollBy { x, y -> state.panBy(Offset(-x, -y)) != Offset.Zero }
    }
}

/** One image on its ground, as large as the display. [side] is -1 before the current one, and 1 after it. */
@Composable
private fun ImagePage(
    state: ImageViewerState,
    item: ImageViewerItem,
    side: Int,
    text: ImageViewerText,
    onRetry: (key: Any) -> Unit,
) {
    Box(
        Modifier
            .fillMaxSize()
            .offset {
                val width = state.frame?.display?.width ?: 0f
                IntOffset((state.moved + side * width).roundToInt(), 0)
            }
            .clipToBounds()
            .background(item.ground)
            // A neighbour is only there to be ready: neither a screen reader nor Tab goes to it.
            .then(if (side == 0) Modifier else Modifier.clearAndSetSemantics {}),
    ) {
        if (LocalInspectionMode.current || LocalForceFakeImages.current) {
            CrossfadeImage(
                sourceInfo = item.source,
                imagePlaceholder = Icon.Warning,
                contentDescription = null,
                modifier = Modifier.atPlace({ state.offsetOf(item) }, { state.placeOf(item).image }),
                forceGenBitmap = true,
            )
        } else {
            LoadedPage(state, item, isCurrent = side == 0, text, onRetry)
        }
    }
}

@Composable
private fun LoadedPage(
    state: ImageViewerState,
    item: ImageViewerItem,
    isCurrent: Boolean,
    text: ImageViewerText,
    onRetry: (key: Any) -> Unit,
) {
    var attempt by remember(item.source) { mutableIntStateOf(0) }
    when (val image = rememberViewerImage(item.source, attempt)) {
        is ViewerImage.Loaded -> DrawnPage(state, item, image.image)

        is ViewerImage.Loading -> {
            val standIn = image.standIn
            if (standIn != null) {
                DrawnPage(state, item, standIn)
            } else {
                LoadingImage(
                    colorScheme = item.colorScheme,
                    modifier = Modifier
                        .atPlace({ state.offsetOf(item) }, { state.placeOf(item).image })
                        .testTag(IMAGE_VIEWER_LOADING_TAG),
                )
            }
        }

        is ViewerImage.Failed -> FailedImage(item.colorScheme, text.failed, text.retry, isCurrent) {
            attempt++
            onRetry(item.key)
        }
    }
}

@Composable
private fun DrawnPage(state: ImageViewerState, item: ImageViewerItem, image: DrawnImage) {
    Canvas(Modifier.fillMaxSize()) {
        drawViewerImage(image, topLeft = state.offsetOf(item), size = state.placeOf(item).image)
    }
}

/** The image's place, flashing as SAGE's placeholders do. Its size is known, so nothing moves when it comes. */
@Composable
internal fun LoadingImage(colorScheme: ColorScheme, modifier: Modifier) {
    MaterialTheme(colorScheme = colorScheme) {
        ElevatedRoundRect(modifier) { Flasher() }
    }
}

/** The test tag of the placeholder of an image that is still loading. */
const val IMAGE_VIEWER_LOADING_TAG = "sage.imageViewer.loading"

/** What is shown for an image that couldn't be loaded. Only the current one's button can have the focus. */
@Composable
internal fun FailedImage(
    colorScheme: ColorScheme,
    message: String,
    retry: String,
    isCurrent: Boolean,
    onRetry: () -> Unit,
) {
    // The message is drawn in the outline colour, which is meant for the background and not for this ground.
    MaterialTheme(colorScheme = colorScheme.copy(outline = colorScheme.onSurface)) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                EmptyListIndicator(
                    model = ErrorStateListModel(
                        failedOperationName = OPERATION_LOAD_IMAGE,
                        errorString = message,
                        error = ImageNotLoaded,
                    ),
                    modifier = Modifier,
                    showDebug = false,
                )
                Button(onClick = onRetry, modifier = Modifier.focusProperties { canFocus = isCurrent }) {
                    Text(retry)
                }
            }
        }
    }
}

/** Makes this [size] at [offset] in the space there is, both in pixels, read only when it is laid out. */
internal fun Modifier.atPlace(offset: () -> Offset, size: () -> Size) = layout { measurable, constraints ->
    val image = size()
    val placeable = measurable.measure(Constraints.fixed(image.width.roundToInt(), image.height.roundToInt()))
    layout(constraints.maxWidth, constraints.maxHeight) {
        val topLeft = offset()
        placeable.place(topLeft.x.roundToInt(), topLeft.y.roundToInt())
    }
}

/** The image loader has logged the real cause. */
private object ImageNotLoaded : Exception() {
    private fun readResolve(): Any = ImageNotLoaded
}

private const val OPERATION_LOAD_IMAGE = "imageViewer.loadImage"
