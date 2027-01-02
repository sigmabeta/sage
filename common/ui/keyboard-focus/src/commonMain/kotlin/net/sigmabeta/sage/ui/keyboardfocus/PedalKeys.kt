package net.sigmabeta.sage.ui.keyboardfocus

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalWindowInfo
import kotlinx.coroutines.flow.collectLatest

/**
 * Calls [onPress] once for each press of a [pedalKey], whatever has focus. Apply it once, to the
 * container that holds the whole UI.
 *
 * While [onPress] is not `null`:
 * - The pedal keys are taken before the focused element sees them, so a slider or a text field gets no
 *   Left or Right. Every other key passes through.
 * - A key that is held counts once. One held since before [onPress] was set doesn't count, where that can be
 *   told: on Android always, elsewhere if its key-down came through here.
 * - Compose sends keys only along the focused path, so when nothing in the container has focus, the container
 *   itself takes it. That draws nothing, opens no on-screen keyboard and adds no stop for Tab, which goes on to
 *   the content. Focus outside the container, in the same window, is taken from there too.
 * - Keys go to a dialog or a menu while it is open, as it has a focus of its own.
 *
 * While [onPress] is `null`, keys and focus are as they would be without this modifier.
 */
@Composable
fun Modifier.pedalKeys(onPress: ((PedalKey) -> Unit)?): Modifier {
    val currentOnPress by rememberUpdatedState(onPress)
    val presses = remember { PedalPresses() }
    val focus = remember { FocusKeeper() }
    val isOn = onPress != null
    val window = LocalWindowInfo.current

    LaunchedEffect(isOn, window) {
        snapshotFlow { window.isWindowFocused }.collectLatest { isWindowFocused ->
            when {
                !isWindowFocused -> presses.forget()
                isOn -> focus.keep()
            }
        }
    }

    val keys = onPreviewKeyEvent { event ->
        val pedal = pedalKey(event.key) ?: return@onPreviewKeyEvent false
        val press = currentOnPress
        // Followed while off too, so that a key held since then is known.
        when (event.type) {
            KeyEventType.KeyDown -> if (presses.down(event.key, event.isRepeat())) press?.invoke(pedal)
            KeyEventType.KeyUp -> presses.up(event.key)
        }
        press != null
    }
    return if (isOn) keys.then(focus.modifier) else keys
}
