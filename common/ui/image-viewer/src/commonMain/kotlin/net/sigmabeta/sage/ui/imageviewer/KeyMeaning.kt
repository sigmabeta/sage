package net.sigmabeta.sage.ui.imageviewer

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.input.key.Key

/** What a key does in the viewer. */
internal sealed interface KeyMeaning {
    /** Moves [step] images on: 1 is the next, -1 the previous. */
    data class Move(val step: Int) : KeyMeaning

    /** Moves the image by [steps] arrow steps and [displays] heights of the display. */
    data class Scroll(val steps: Offset = Offset.Zero, val displays: Float = 0f) : KeyMeaning {
        fun distance(display: Size, step: Float): Offset {
            // Not multiplied out for a whole-image scroll: infinity times zero is not a number.
            val y = if (displays == 0f) steps.y * step else displays * display.height
            return Offset(steps.x * step, y)
        }
    }

    data object ToggleControls : KeyMeaning

    data object Close : KeyMeaning
}

/** What [key] does, or null for a key the viewer leaves alone. */
internal fun keyMeaning(key: Key, isShiftPressed: Boolean): KeyMeaning? =
    if (isShiftPressed) shiftKeyMeaning(key) ?: plainKeyMeaning(key) else plainKeyMeaning(key)

private fun shiftKeyMeaning(key: Key): KeyMeaning? = when (key) {
    Key.DirectionLeft -> KeyMeaning.Scroll(steps = Offset(1f, 0f))
    Key.DirectionRight -> KeyMeaning.Scroll(steps = Offset(-1f, 0f))
    Key.Spacebar -> KeyMeaning.Scroll(displays = PAGE)
    else -> null
}

private fun plainKeyMeaning(key: Key): KeyMeaning? = when (key) {
    Key.DirectionLeft -> KeyMeaning.Move(-1)
    Key.DirectionRight -> KeyMeaning.Move(1)
    Key.DirectionUp -> KeyMeaning.Scroll(steps = Offset(0f, 1f))
    Key.DirectionDown -> KeyMeaning.Scroll(steps = Offset(0f, -1f))
    Key.PageUp -> KeyMeaning.Scroll(displays = PAGE)
    Key.PageDown, Key.Spacebar -> KeyMeaning.Scroll(displays = -PAGE)
    Key.MoveHome -> KeyMeaning.Scroll(displays = Float.POSITIVE_INFINITY)
    Key.MoveEnd -> KeyMeaning.Scroll(displays = Float.NEGATIVE_INFINITY)
    Key.Enter, Key.NumPadEnter -> KeyMeaning.ToggleControls
    Key.Escape, Key.Back -> KeyMeaning.Close
    else -> null
}

/** A page keeps a little of the last one in sight. */
private const val PAGE = 0.9f
