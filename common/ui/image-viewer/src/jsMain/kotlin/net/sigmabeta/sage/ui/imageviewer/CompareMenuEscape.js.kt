package net.sigmabeta.sage.ui.imageviewer

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import kotlinx.browser.window
import org.w3c.dom.events.Event

@Composable
internal actual fun HoldMenuEscape(isOpen: Boolean, onEscape: () -> Unit) {
    val currentOnEscape by rememberUpdatedState(onEscape)
    DisposableEffect(isOpen) {
        if (!isOpen) {
            onDispose {}
        } else {
            val listener: (Event) -> Unit = { event ->
                val raw: dynamic = event
                val key = raw.key as? String
                if (key == "Escape") {
                    event.preventDefault()
                    event.stopImmediatePropagation()
                    if (raw.repeat != true) currentOnEscape()
                }
            }
            window.addEventListener("keydown", listener, true)
            onDispose { window.removeEventListener("keydown", listener, true) }
        }
    }
}
