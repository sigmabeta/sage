package net.sigmabeta.sage.ui.imageviewer

import androidx.compose.material3.ColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color
import net.sigmabeta.sage.appcomm.SageAction
import net.sigmabeta.sage.images.SourceInfo

/**
 * One image in an [ImageViewer].
 *
 * @property key identifies the image across changes to the list, and is saved, so it must be saveable: a
 *   Long, an Int or a String. Unique in the list. An item can change its [source] and keep its key.
 * @property source what SAGE's image loader loads, at its original size.
 * @property widthDp the image's width at Real size, where one of its dp is one of the display's.
 * @property heightDp the same for its height.
 * @property startScale the scale it opens at; 1 is Real size. The caller works it out from the window's size,
 *   and again when that changes.
 * @property description what accessibility services call the image.
 * @property colorScheme what the viewer draws in the image's place: the loading placeholder, and the message
 *   when it failed. It matches the image rather than the app, so a dark image has a dark place.
 * @property stateDescription more that accessibility services say about the image, such as its caption.
 * @property note a short text about [startScale], shown for a moment when the image opens at that scale with
 *   the bars hidden; blank for none.
 * @property ground what is around the image where it doesn't cover the display.
 */
@Immutable
data class ImageViewerItem(
    val key: Any,
    val source: SourceInfo,
    val widthDp: Float,
    val heightDp: Float,
    val startScale: Float,
    val description: String,
    val colorScheme: ColorScheme,
    val stateDescription: String = "",
    val note: String = "",
    val ground: Color = colorScheme.surfaceContainerHighest,
) {
    init {
        require(widthDp > 0f && heightDp > 0f) { "The size must be positive, was $widthDp x $heightDp" }
        require(startScale > 0f) { "startScale must be positive, was $startScale" }
    }
}

/** The viewer's own texts, from the app's string table. All but [failed] and [retry] are only spoken. */
@Immutable
data class ImageViewerText(
    val back: String,
    val previous: String,
    val next: String,
    val showControls: String,
    val hideControls: String,
    val failed: String,
    val retry: String,
)

/**
 * What the bottom panel says about the current image.
 *
 * @property heading one line between the buttons for the previous and the next image.
 * @property text shown whole; it scrolls inside the panel when it is long.
 * @property scaleButton the text of the button that switches between the image's start scale and Real size, or
 *   null for no button. Choose it from [ImageViewerState.isRealSize], and leave it out when
 *   [ImageViewerState.startsAtRealSize].
 * @property labels drawn before the button, such as a `LabelRow` from `:common:ui:composables`; null for none.
 */
@Immutable
class ImageViewerPanel(
    val heading: String,
    val text: String,
    val scaleButton: String? = null,
    val labels: (@Composable () -> Unit)? = null,
)

/**
 * What the reader did in the viewer. The viewer has already acted on each: they are for what the app keeps
 * itself, such as the address or Telemetry. Closing is [SageAction.DeviceBack], which the app does.
 */
sealed class ImageViewerAction : SageAction() {
    /** Another image is the current one. */
    data class CurrentChanged(val key: Any) : ImageViewerAction()

    /** The bars and the panel were shown, or hidden. */
    data class BarsToggled(val isVisible: Boolean) : ImageViewerAction()

    /** The reader chose Real size, or went back to each image's start scale. */
    data class RealSizeToggled(val isRealSize: Boolean) : ImageViewerAction()

    /** The image that failed is being loaded again. */
    data class Retry(val key: Any) : ImageViewerAction()
}
