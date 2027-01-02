package net.sigmabeta.sage.ui.imageviewer

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.input.key.KeyEvent
import kotlinx.browser.window
import org.w3c.dom.events.Event

@Composable
internal actual fun rememberKeyRepeats(): KeyRepeats {
    val repeats = remember { BrowserKeyRepeats() }
    DisposableEffect(repeats) {
        window.addEventListener("keydown", repeats.listener, true)
        onDispose { window.removeEventListener("keydown", repeats.listener, true) }
    }
    return repeats
}

/** The browser's event says it, but Compose's hides that event. So this looks at it first, on its way to the canvas. */
private class BrowserKeyRepeats : KeyRepeats {
    private var isRepeat = false

    val listener: (Event) -> Unit = { event ->
        val raw: dynamic = event
        isRepeat = raw.repeat == true
    }

    override fun isRepeat(event: KeyEvent): Boolean = isRepeat
}
