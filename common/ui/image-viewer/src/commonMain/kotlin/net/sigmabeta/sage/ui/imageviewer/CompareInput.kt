package net.sigmabeta.sage.ui.imageviewer

import androidx.compose.foundation.MutatePriority
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.rememberScrollable2DState
import androidx.compose.foundation.gestures.scrollable2D
import androidx.compose.foundation.gestures.stopScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.key.utf16CodePoint
import androidx.compose.ui.input.pointer.AwaitPointerEventScope
import androidx.compose.ui.input.pointer.PointerEvent
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.changedToUpIgnoreConsumed
import androidx.compose.ui.input.pointer.isCtrlPressed
import androidx.compose.ui.input.pointer.isMetaPressed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChangeIgnoreConsumed
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.input.pointer.util.addPointerInputChange
import androidx.compose.ui.unit.Density
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.ImmutableMap
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.persistentMapOf
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch
import net.sigmabeta.sage.appcomm.ActionSink
import net.sigmabeta.sage.appcomm.SageAction
import kotlin.math.exp
import kotlin.math.ln

/** Everything a pointer does to the images. */
@Composable
internal fun Modifier.compareGestures(state: ImageCompareState): Modifier {
    // The wheel and the trackpad, by each platform's own rules. The fingers' input inside takes its drags first.
    val scrollable = rememberScrollable2DState { delta -> state.panBy(delta) }
    val scope = rememberCoroutineScope()
    // Undispatched, so that the scroll has stopped before it can move the image again.
    val stopScroll: () -> Unit = {
        scope.launch(start = CoroutineStart.UNDISPATCHED) { scrollable.stopScroll(MutatePriority.PreventUserInput) }
    }
    return pointerInput(state, scrollable) { awaitPointerEventScope { while (true) zoomByWheel(state, stopScroll) } }
        .scrollable2D(scrollable)
        .pointerInput(state) { awaitEachGesture { followGesture(state) } }
}

/**
 * Ctrl or Cmd with the wheel zooms, and so does a pinch on a trackpad, which a browser reports as the same. It is
 * taken before the scrolling sees it, which would pan by it while it still moves from the last turn. That it is always
 * consumed keeps the browser from zooming the page.
 */
private suspend fun AwaitPointerEventScope.zoomByWheel(state: ImageCompareState, stopScroll: () -> Unit) {
    val event = awaitPointerEvent(PointerEventPass.Initial)
    val isZoom = event.keyboardModifiers.isCtrlPressed || event.keyboardModifiers.isMetaPressed
    if (event.type != PointerEventType.Scroll || !isZoom) return
    stopScroll()
    event.changes.forEach { change ->
        if (change.scrollDelta.y != 0f) state.zoomBy(wheelZoom(change.scrollDelta.y, wheelNotch), change.position)
        change.consume()
    }
}

/**
 * The factor for a wheel that turned by [delta], where [notch] is one notch of a mouse. A browser sends the steps of
 * a pinch as the logarithm of how much it enlarges, in hundredths, so those come out as large as the fingers'.
 */
internal fun wheelZoom(delta: Float, notch: Float): Float {
    val largest = ln(ZOOM_STEP)
    return exp((-delta / notch).coerceIn(-largest, largest))
}

/**
 * Follows the fingers, or the mouse's main button, from the first one down to the last one up. One finger taps,
 * swipes or pans, which is decided once, past the touch slop. A second one cancels that, and the two zoom and pan;
 * the one that stays then goes on panning.
 *
 * The system or the browser can take the gesture away, for one of its own. The fingers' release then comes already
 * consumed, and is neither a tap nor the end of a swipe.
 */
private suspend fun AwaitPointerEventScope.followGesture(state: ImageCompareState) {
    val down = awaitFirstDown(requireUnconsumed = false)
    // A button inside, such as Retry, takes its own taps, but a drag that starts on it is the view's.
    val canTap = !down.isConsumed
    val gesture = CompareGesture(state, down, viewConfiguration.touchSlop)
    var isFinished = false
    try {
        do {
            val event = awaitPointerEvent()
            gesture.onEvent(event)
        } while (event.changes.any { it.pressed })
        isFinished = true
        gesture.release()?.takeIf { canTap }?.let { up ->
            up.consume()
            state.tap(up.position)
        }
    } finally {
        if (!isFinished) state.release()
    }
}

/** One gesture, from the first finger going down to the last one lifting. */
private class CompareGesture(
    private val state: ImageCompareState,
    down: PointerInputChange,
    private val touchSlop: Float,
) {
    private val velocity = VelocityTracker().apply { addPointerInputChange(down) }
    private var travelled = Offset.Zero
    private var drag: ViewerDrag? = null
    private var last = down
    private var hadSecondFinger = false
    private var isTakenAway = false
    private var isPinching = false

    init {
        state.press()
    }

    fun onEvent(event: PointerEvent) {
        val pressed = event.changes.count { it.pressed }
        if (pressed > 1 && !hadSecondFinger) {
            hadSecondFinger = true
            drag = null
            state.release()
        }
        if (!hadSecondFinger) {
            event.changes.firstOrNull { it.id == last.id }?.let(::onMove)
            return
        }
        // Both count only the fingers that are down before and after, so that one lifting moves nothing.
        if (pressed > 1) {
            isPinching = true
            val zoom = event.calculateZoom()
            if (zoom != 1f) state.zoomBy(zoom, event.calculateCentroid(useCurrent = false))
        } else if (isPinching) {
            isPinching = false
            state.endPinch()
        }
        state.panBy(event.calculatePan())
        // All of it, from the second finger's press on, or a browser would zoom the page.
        event.changes.forEach { it.consume() }
    }

    private fun onMove(change: PointerInputChange) {
        last = change
        isTakenAway = change.changedToUpIgnoreConsumed() && change.isConsumed
        if (isTakenAway) return
        velocity.addPointerInputChange(change)
        val delta = change.positionChangeIgnoreConsumed()
        travelled += delta
        val current = drag
        val distance = travelled.getDistance()
        if (current != null) {
            state.dragBy(current, delta)
            change.consume()
        } else if (distance > touchSlop) {
            // From where it passed the slop, so that the image doesn't jump by it.
            drag = state.startDrag(travelled).also { state.dragBy(it, travelled * (1f - touchSlop / distance)) }
            change.consume()
        }
    }

    /** Ends the gesture, and returns the change that lifted the finger if it was a tap, however long. */
    fun release(): PointerInputChange? {
        val ended = drag
        if (ended != null && !isTakenAway) {
            val speed = velocity.calculateVelocity()
            state.endDrag(ended, Offset(speed.x, speed.y))
        } else {
            state.release()
        }
        return last.takeIf { ended == null && !hadSecondFinger && !isTakenAway }
    }
}

/** Calls [onRelease] after any pointer was released in here, once what it was on has acted. */
internal fun Modifier.onPointerRelease(onRelease: () -> Unit): Modifier = pointerInput(onRelease) {
    awaitPointerEventScope {
        while (true) {
            if (awaitPointerEvent(PointerEventPass.Final).type == PointerEventType.Release) onRelease()
        }
    }
}

/** The comparison's keys, once nothing inside has taken them. */
internal class CompareKeys(private val state: ImageCompareState) {
    var pickers: ImmutableList<ComparePicker> = persistentListOf()
    var keyActions: ImmutableMap<Key, SageAction> = persistentMapOf()
    var actionSink: ActionSink = ActionSink { }
    var onClose: () -> Unit = {}
    var menu: CompareMenuState = CompareMenuState()

    private val onRelease = ActOnRelease()

    /** The key that is down. Its repeats would make the image flicker. */
    private var held: Key? = null

    fun onKey(event: KeyEvent): Boolean {
        val isDown = event.type == KeyEventType.KeyDown
        val isBack = event.key == Key.Escape || event.key == Key.Back
        return when {
            menu.spent.swallow(event.key, isDown) -> true
            isBack && menu.isOpen -> {
                if (isDown) {
                    menu.spent.spend(event.key)
                    menu.dismiss()
                }
                true
            }
            else -> onOtherKey(event, isDown)
        }
    }

    private fun onOtherKey(event: KeyEvent, isDown: Boolean): Boolean {
        val isRepeat = isDown && held == event.key
        held = event.key.takeIf { isDown }
        val meaning = compareKeyMeaning(
            key = event.key,
            isShiftPressed = event.isShiftPressed,
            isOnControl = !state.hasFocus,
            codePoint = event.utf16CodePoint,
        )
        return when {
            event.isLeftAlone() -> false

            meaning == null -> onAppKey(event, isRepeat)

            meaning is CompareKeyMeaning.AsInViewer -> onViewerKey(event, meaning.meaning)

            isDown -> onKeyDown(meaning, isRepeat)

            else -> true
        }
    }

    /**
     * The window lost the focus, and with it the release of whatever key is down. A key a menu has spent stays
     * spent: closing a popup can take the window's focus with it.
     */
    fun forgetHeld() {
        held = null
    }

    private fun onKeyDown(meaning: CompareKeyMeaning, isRepeat: Boolean): Boolean {
        when {
            meaning is CompareKeyMeaning.ZoomBy -> state.zoomInSteps(meaning.factor)
            isRepeat -> Unit
            meaning == CompareKeyMeaning.Flip -> state.flip()
            meaning == CompareKeyMeaning.ToggleBoth -> state.toggleBoth()
            meaning == CompareKeyMeaning.ToggleHighlight -> state.toggleHighlight()
            meaning == CompareKeyMeaning.ZoomToChange -> state.zoomToChange()
            meaning == CompareKeyMeaning.Fit -> state.zoomToFit()
        }
        return true
    }

    private fun onViewerKey(event: KeyEvent, meaning: KeyMeaning): Boolean {
        when {
            meaning is KeyMeaning.Close -> onRelease.onKey(event, meaning, onClose)
            event.type != KeyEventType.KeyDown -> Unit
            meaning is KeyMeaning.Scroll -> scroll(meaning)
            meaning is KeyMeaning.Move -> if (meaning.step > 0) state.goForward() else state.goBack()
        }
        return true
    }

    private fun scroll(meaning: KeyMeaning.Scroll) {
        val step = Density(state.stage?.density ?: 1f).run { ARROW_STEP.toPx() }
        val display = state.currentItem?.let(state::viewOf)?.viewport ?: Size.Zero
        state.panBy(meaning.distance(display, step))
    }

    private fun onAppKey(event: KeyEvent, isRepeat: Boolean): Boolean {
        val isDown = event.type == KeyEventType.KeyDown
        val picker = pickers.firstOrNull { it.key == event.key }
        val action = keyActions[event.key]
        if (picker != null) {
            val option = picker.optionAfter(if (event.isShiftPressed) -1 else 1)
            if (isDown && option != null) actionSink.sendAction(ImageCompareAction.PickerSelected(picker.id, option.id))
        } else if (action != null && isDown && !isRepeat) {
            actionSink.sendAction(action)
        }
        return picker != null || action != null
    }
}
