package net.sigmabeta.sage.ui.desktopwindow

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalWindowInfo

/** Whether [key] means Back on desktop: Escape and Backspace, and nothing else. */
fun isBackKey(key: Key): Boolean = key == Key.Escape || key == Key.Backspace

/** Tracks the Back keys currently held down for one desktop window. */
internal class HeldBackKeys {
    private val held = mutableSetOf<Key>()

    /** Records a KeyDown; true when this is a new press rather than auto-repeat. */
    fun press(key: Key): Boolean = held.add(key)

    /** Records a KeyUp. */
    fun release(key: Key) {
        held.remove(key)
    }

    /** Forgets every held key while the window is unfocused. */
    fun onFocusChanged(isFocused: Boolean) {
        if (!isFocused) held.clear()
    }
}

/** Routes Escape and Backspace to [onBack]. */
class BackKeyHandler(private val onBack: () -> Unit) {
    private val held = HeldBackKeys()

    /** The window's key handler. */
    fun onKeyEvent(event: KeyEvent): Boolean = when {
        !isBackKey(event.key) -> false

        event.type == KeyEventType.KeyDown -> {
            if (held.press(event.key)) onBack()
            true
        }

        event.type == KeyEventType.KeyUp -> {
            held.release(event.key)
            true
        }

        else -> false
    }

    fun onFocusChanged(isFocused: Boolean) = held.onFocusChanged(isFocused)

    /** Call inside the window's content. */
    @Composable
    fun TrackWindowFocus() {
        val isWindowFocused = LocalWindowInfo.current.isWindowFocused
        LaunchedEffect(isWindowFocused) { onFocusChanged(isWindowFocused) }
    }
}
