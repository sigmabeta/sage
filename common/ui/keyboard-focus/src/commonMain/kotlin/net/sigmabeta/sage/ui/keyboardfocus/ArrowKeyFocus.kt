package net.sigmabeta.sage.ui.keyboardfocus

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalFocusManager

/**
 * Makes the arrow keys move focus the way a D-pad does on Android.
 *
 * Compose on desktop and the web wires only Tab and Shift-Tab to focus traversal, so without this
 * focus never moves with the arrow keys. Apply it once, high in the tree, to the container that
 * holds the whole UI.
 *
 * It listens in the bubble phase, so the focused element sees each key first: a text field uses
 * Left and Right for its caret while that can move, and a focused item that handles arrows keeps them.
 * Only keys nobody consumed reach this modifier.
 *
 * The result of the move is returned as the result of the key event. A press that moves focus is
 * consumed; a press at the edge, where focus cannot move, is not, so it is not swallowed and a
 * lazy list can still compose the next row before focus steps onto it.
 */
@Composable
fun Modifier.arrowKeyFocus(): Modifier {
    val focusManager = LocalFocusManager.current
    return onKeyEvent { event ->
        val direction = if (event.type == KeyEventType.KeyDown) arrowFocusDirection(event.key) else null
        direction != null && focusManager.moveFocus(direction)
    }
}

/** The direction an arrow key moves focus in, or `null` for every other key. */
fun arrowFocusDirection(key: Key): FocusDirection? = when (key) {
    Key.DirectionUp -> FocusDirection.Up
    Key.DirectionDown -> FocusDirection.Down
    Key.DirectionLeft -> FocusDirection.Left
    Key.DirectionRight -> FocusDirection.Right
    else -> null
}
