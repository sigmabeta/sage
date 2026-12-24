package net.sigmabeta.sage.ui.composables.utils

import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type

/**
 * For a text field: keeps a Left or Right press that can't move the cursor any further from moving the focus instead.
 *
 * Compose's state-based text fields leave such a press to whoever is above them. They do handle the presses that select
 * or move by word, at the edge too. Any other modifier's press isn't theirs, such as Alt+Left, which is Back in a
 * browser on Windows and Linux, so this leaves it alone. Up and Down still leave a single-line field.
 */
fun Modifier.keepLeftAndRightKeys(): Modifier = onKeyEvent { event ->
    event.type == KeyEventType.KeyDown &&
        event.key in LEFT_AND_RIGHT &&
        !event.isAltPressed && !event.isCtrlPressed && !event.isMetaPressed
}

private val LEFT_AND_RIGHT =
    setOf(Key.DirectionLeft, Key.DirectionRight, Key.NumPadDirectionLeft, Key.NumPadDirectionRight)
