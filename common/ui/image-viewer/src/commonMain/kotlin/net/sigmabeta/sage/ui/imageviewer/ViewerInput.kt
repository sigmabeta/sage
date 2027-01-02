package net.sigmabeta.sage.ui.imageviewer

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.AwaitPointerEventScope
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.changedToUpIgnoreConsumed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.positionChangeIgnoreConsumed
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.input.pointer.util.addPointerInputChange
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp

/**
 * The viewer's keys, once nothing inside has taken them: a focused control keeps Enter and Space. A key with
 * Ctrl, Alt or Meta is the browser's or the system's.
 */
@Composable
internal fun Modifier.viewerKeys(state: ImageViewerState, onToggle: () -> Unit, onClose: () -> Unit): Modifier {
    val keys = remember(state) { ViewerKeys(state) }
    keys.onToggle = onToggle
    keys.onClose = onClose
    return onKeyEvent(keys::onKey)
}

private class ViewerKeys(private val state: ImageViewerState) {
    var onToggle: () -> Unit = {}
    var onClose: () -> Unit = {}

    private val onRelease = ActOnRelease()

    fun onKey(event: KeyEvent): Boolean {
        val meaning = if (event.isLeftAlone()) null else keyMeaning(event.key, event.isShiftPressed)
        when {
            meaning == KeyMeaning.ToggleControls -> onRelease.onKey(event, meaning, onToggle)
            meaning == KeyMeaning.Close -> onRelease.onKey(event, meaning, onClose)
            meaning != null && event.type == KeyEventType.KeyDown -> onKeyDown(meaning)
        }
        return meaning != null
    }

    private fun onKeyDown(meaning: KeyMeaning) {
        when (meaning) {
            is KeyMeaning.Move -> if (meaning.step > 0) state.goForward() else state.goBack()

            is KeyMeaning.Scroll -> {
                val frame = state.frame
                val step = Density(frame?.density ?: 1f).run { ARROW_STEP.toPx() }
                state.press()
                state.releaseCaught()
                state.panBy(meaning.distance(frame?.display ?: Size.Zero, step))
            }

            KeyMeaning.Close, KeyMeaning.ToggleControls -> Unit
        }
    }
}

/**
 * For a key that acts when it comes up, if it went down here. Enter, so that holding it doesn't flicker the bars;
 * Escape and Back, because the viewer is gone once it has closed, and the repeats of a key still held would reach
 * the screen below and go back there too.
 */
internal class ActOnRelease {
    private var pressed: KeyMeaning? = null

    fun onKey(event: KeyEvent, meaning: KeyMeaning, act: () -> Unit) {
        val isReleased = event.type == KeyEventType.KeyUp && pressed == meaning
        pressed = meaning.takeIf { event.type == KeyEventType.KeyDown }
        if (isReleased) act()
    }

    fun forget() {
        pressed = null
    }
}

/** Whether a key is the browser's or the system's, or Escape where the app listens for it. */
internal fun KeyEvent.isLeftAlone(): Boolean =
    isCtrlPressed || isAltPressed || isMetaPressed || (key == Key.Escape && !closesOnEscape)

/** How far an arrow key scrolls or pans. */
internal val ARROW_STEP = 64.dp

/**
 * The viewer's drags and taps, with one finger or the mouse's main button. What a drag means is decided once,
 * past the touch slop. A press catches an image that is moving; without a drag it then only lets it settle.
 *
 * Every move of two fingers is consumed, or a browser would zoom the page.
 */
@Composable
internal fun Modifier.viewerGestures(state: ImageViewerState, onTap: () -> Unit): Modifier {
    val currentOnTap by rememberUpdatedState(onTap)
    return pointerInput(state) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false)
            // A button inside, such as Retry, takes its own taps, but a drag that starts on it is the viewer's.
            val canTap = !down.isConsumed
            val gesture = ViewerGesture(state, down, viewConfiguration.touchSlop)
            var isFinished = false
            try {
                val up = follow(down, gesture)
                isFinished = true
                val canBeTap = gesture.release() && canTap
                if (canBeTap && up != null && up.isTapAfter(down, viewConfiguration.longPressTimeoutMillis)) {
                    up.consume()
                    currentOnTap()
                }
            } finally {
                if (!isFinished) gesture.cancel()
            }
        }
    }
}

private fun PointerInputChange.isTapAfter(down: PointerInputChange, longPressMillis: Long): Boolean =
    !isConsumed && uptimeMillis - down.uptimeMillis < longPressMillis

/** Feeds [gesture] until the finger that went [down] lifts, and returns that change; null if it was lost. */
private suspend fun AwaitPointerEventScope.follow(
    down: PointerInputChange,
    gesture: ViewerGesture,
): PointerInputChange? {
    while (true) {
        val event = awaitPointerEvent()
        val change = event.changes.firstOrNull { it.id == down.id }
        if (event.changes.count { it.pressed } > 1) {
            gesture.onSecondFinger()
            event.changes.filter { it.positionChange() != Offset.Zero }.forEach { it.consume() }
        }
        when {
            change == null -> return null
            change.changedToUpIgnoreConsumed() -> return change.also(gesture::onMove)
            else -> gesture.onMove(change)
        }
    }
}

/** One press, from going down to lifting. */
private class ViewerGesture(
    private val state: ImageViewerState,
    down: PointerInputChange,
    private val touchSlop: Float,
) {
    private val velocity = VelocityTracker().apply { addPointerInputChange(down) }
    private val hasCaught = state.press()
    private var travelled = Offset.Zero
    private var drag: ViewerDrag? = null
    private var hadSecondFinger = false

    fun onSecondFinger() {
        hadSecondFinger = true
    }

    fun onMove(change: PointerInputChange) {
        velocity.addPointerInputChange(change)
        val delta = change.positionChangeIgnoreConsumed()
        travelled += delta
        val current = drag
        val distance = travelled.getDistance()
        if (current != null) {
            state.dragBy(current, delta)
            change.consume()
        } else if (distance > touchSlop && !hadSecondFinger) {
            // From where it passed the slop, so that the image doesn't jump by it.
            drag = state.startDrag(travelled).also { state.dragBy(it, travelled * (1f - touchSlop / distance)) }
            change.consume()
        }
    }

    /** Ends the gesture, and returns whether it can have been a tap. */
    fun release(): Boolean {
        val ended = drag
        if (ended != null) {
            val speed = velocity.calculateVelocity()
            state.endDrag(ended, Offset(speed.x, speed.y))
        } else if (hasCaught) {
            state.releaseCaught()
        }
        return ended == null && !hasCaught && !hadSecondFinger && travelled.getDistance() <= touchSlop
    }

    /** The gesture was taken away: nothing else will settle the image. */
    fun cancel() = state.releaseCaught()
}
