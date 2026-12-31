package net.sigmabeta.sage.ui.imageviewer

import androidx.compose.animation.rememberSplineBasedDecay
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.constrain
import net.sigmabeta.sage.appcomm.ActionSink
import net.sigmabeta.sage.appcomm.SageAction
import net.sigmabeta.sage.ui.composables.LocalAnimationScale
import net.sigmabeta.sage.ui.composables.scaledMillis
import kotlin.math.roundToInt

/**
 * Images over the whole display, one at a time, each at an exact scale.
 *
 * - The reader moves between them by dragging, with Left and Right, or with the panel's buttons. An image
 *   larger than the display scrolls and pans. There is no pinch or double-tap zoom: an image is at its
 *   [ImageViewerItem.startScale] or at Real size.
 * - A tap, or Enter, shows and hides the bars: SAGE's top bar with [title] and [topBarActions], and [panel].
 *   They lie over the image, which doesn't move, and stay until the next tap.
 * - It loads the images next to the current one ahead, and lets the others go.
 * - The tap that hides the bars also asks for [fullscreen]. Leaving that by any means but the app's own is
 *   sent as [SageAction.DeviceBack], as are the top bar's Back and the Back and Escape keys. In a browser,
 *   Escape is left to the app's `installEscapeListener`, which hears it anyway.
 *
 * It lays itself out against the window rather than the space it is given, so the shell's bars must be hidden
 * for its screen, and nothing may clip it.
 *
 * @param items may be empty while there is nothing to show; their keys must be unique.
 * @param panel what the panel says about [ImageViewerState.currentKey]'s image; null for no panel.
 * @param actionSink gets each [ImageViewerAction] and [SageAction.DeviceBack].
 */
@Composable
fun ImageViewer(
    state: ImageViewerState,
    items: List<ImageViewerItem>,
    title: String,
    text: ImageViewerText,
    panel: ImageViewerPanel?,
    actionSink: ActionSink,
    modifier: Modifier = Modifier,
    fullscreen: Fullscreen = rememberFullscreen(),
    topBarActions: @Composable RowScope.() -> Unit = {},
) {
    val windowSize = LocalWindowInfo.current.containerSize
    DriveState(state, items, windowSize, actionSink)
    HoldFullscreen(state, fullscreen, actionSink)

    val focus = remember { FocusRequester() }
    var hasFocus by remember { mutableStateOf(false) }
    // A control that goes, or is disabled, while it has the focus would take the keys with it. One in a hidden
    // bar still has it while the bar fades.
    LaunchedEffect(state.barsVisible, state.canGoBack, state.canGoForward) {
        if (!hasFocus || !state.barsVisible) focus.requestFocus()
    }
    val onToggle = {
        state.toggleBars()
        // Still inside the touch, as a browser asks.
        if (!state.barsVisible) fullscreen.request()
    }
    val onClose = {
        // First, so that the browser ending it can't count as a second Back.
        fullscreen.exit()
        actionSink.sendAction(SageAction.DeviceBack)
    }
    Box(
        modifier
            .fillMaxSize()
            .overWindow(windowSize)
            .onFocusChanged { hasFocus = it.hasFocus }
            .viewerKeys(state, onToggle, onClose),
    ) {
        ImageStage(state, text, focus, onToggle, onRetry = { actionSink.sendAction(ImageViewerAction.Retry(it)) })
        ScaleNote(state, Modifier.align(Alignment.BottomCenter))
        ViewerTopBar(state.barsVisible, title, text.back, onClose, topBarActions)
        if (panel != null) ViewerPanel(state, panel, text, Modifier.align(Alignment.BottomCenter))
    }
}

/** Gives [state] what is shown, and what it needs to move it. */
@Composable
private fun DriveState(
    state: ImageViewerState,
    items: List<ImageViewerItem>,
    windowSize: IntSize,
    actionSink: ActionSink,
) {
    val density = LocalDensity.current.density
    val frame = remember(items, windowSize, density) {
        ViewerFrame(items, Size(windowSize.width.toFloat(), windowSize.height.toFloat()), density)
    }
    // Not in an effect: what is drawn in this composition reads it.
    if (state.frame != frame) state.frame = frame
    LaunchedEffect(state, frame) {
        // Set again, for whoever read the state earlier in that same composition, such as the panel's caller.
        state.frame = frame
        state.followList()
    }

    val scope = rememberCoroutineScope()
    val decay = rememberSplineBasedDecay<Offset>()
    val animationScale = LocalAnimationScale.current
    val sink by rememberUpdatedState(actionSink)
    DisposableEffect(state, scope, decay, animationScale) {
        val driver = ViewerDriver(
            scope = scope,
            decay = decay,
            motionMillis = {
                val isStill = animationScale <= 0f || prefersReducedMotion()
                if (isStill) 0 else scaledMillis(MOVE_MILLIS, animationScale)
            },
            report = { sink.sendAction(it) },
        )
        state.driver = driver
        onDispose { if (state.driver === driver) state.driver = null }
    }
}

@Composable
private fun HoldFullscreen(state: ImageViewerState, fullscreen: Fullscreen, actionSink: ActionSink) {
    val sink by rememberUpdatedState(actionSink)
    DisposableEffect(fullscreen) {
        val release = fullscreen.hold(onLeft = { sink.sendAction(SageAction.DeviceBack) })
        // Android allows it at any time. A browser has normally been asked in the touch that opened the viewer.
        if (!state.barsVisible) fullscreen.request()
        onDispose(release)
    }
}

/**
 * Lays the content out over the whole window, while taking the space it is given. A shell's top bar pushes its
 * content down until it has gone; the image stays where it is meanwhile. Sideways it follows its place, so
 * that a screen that slides in still does.
 */
private fun Modifier.overWindow(window: IntSize) = layout { measurable, constraints ->
    val placeable = measurable.measure(Constraints.fixed(window.width, window.height))
    val size = constraints.constrain(window)
    layout(size.width, size.height) {
        val top = coordinates?.positionInWindow()?.y ?: 0f
        placeable.place(0, -top.roundToInt())
    }
}

/** How long moving to another image, and changing the scale, take at animation scale one. */
private const val MOVE_MILLIS = 250
