package net.sigmabeta.sage.ui.imageviewer

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.constrain
import kotlinx.coroutines.delay
import net.sigmabeta.sage.appcomm.ActionSink
import net.sigmabeta.sage.appcomm.SageAction
import kotlin.math.roundToInt
import kotlin.time.Duration.Companion.milliseconds

/**
 * Gives the images the focus whenever nothing in the viewer has it. A control that goes, or is disabled, while it
 * has the focus would otherwise take the keys with it.
 *
 * @param whatGoes what the viewer itself takes a control away for.
 * @param isForced whether the images take the focus then even from a control that has it.
 */
@Composable
internal fun KeepFocus(focus: FocusRequester, hasFocus: Boolean, whatGoes: List<Any?>, isForced: Boolean = false) {
    val currentHasFocus by rememberUpdatedState(hasFocus)
    LaunchedEffect(whatGoes) {
        // The focus of a control that has just gone is cleared only at the end of the frame.
        withFrameNanos { }
        if (!currentHasFocus || isForced) focus.requestFocus()
    }
    // What the app takes away. Only after a while, since a screen that is replacing this one takes the focus too,
    // and mustn't lose it to a viewer that is on its way out.
    val isWindowFocused = LocalWindowInfo.current.isWindowFocused
    LaunchedEffect(hasFocus, isWindowFocused) {
        if (!hasFocus && isWindowFocused) {
            delay(FOCUS_LOST)
            focus.requestFocus()
        }
    }
}

/**
 * Keeps [fullscreen] while composed, and sends Back when the reader leaves it by other means than the app's.
 * [onLeft] may take the leave first, such as closing an open menu; when it returns true no Back is sent.
 */
@Composable
internal fun HoldFullscreen(
    fullscreen: Fullscreen,
    asksAtOnce: Boolean,
    actionSink: ActionSink,
    onLeft: (() -> Boolean)? = null,
) {
    val sink by rememberUpdatedState(actionSink)
    val takeLeft by rememberUpdatedState(onLeft)
    DisposableEffect(fullscreen) {
        val release = fullscreen.hold(onLeft = {
            if (takeLeft?.invoke() != true) sink.sendAction(SageAction.DeviceBack)
        })
        // Android allows it at any time. A browser has normally been asked in the touch that opened the viewer.
        if (asksAtOnce) fullscreen.request()
        onDispose(release)
    }
}

/**
 * Lays the content out over the whole window, while taking the space it is given. A shell's top bar pushes its
 * content down until it has gone; the image stays where it is meanwhile. Sideways it follows its place, so
 * that a screen that slides in still does.
 */
internal fun Modifier.overWindow(window: IntSize) = layout { measurable, constraints ->
    val placeable = measurable.measure(Constraints.fixed(window.width, window.height))
    val size = constraints.constrain(window)
    layout(size.width, size.height) {
        val top = coordinates?.positionInWindow()?.y ?: 0f
        placeable.place(0, -top.roundToInt())
    }
}

/** Longer than a screen takes to replace another. */
private val FOCUS_LOST = 500.milliseconds
