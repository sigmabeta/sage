package net.sigmabeta.sage.webshell

import kotlinx.browser.window
import org.w3c.dom.events.Event

/**
 * Calls [onBack] for every Escape press that [isBackKey] accepts, listening on `window`. Returns a
 * function that removes the listener.
 */
fun installEscapeListener(onBack: () -> Unit): () -> Unit {
    val handler: (Event) -> Unit = { event ->
        if (isBackKey(keyPressOf(event))) onBack()
    }
    window.addEventListener("keydown", handler)
    return { window.removeEventListener("keydown", handler) }
}

private fun keyPressOf(event: Event): KeyPress {
    val raw: dynamic = event
    val target: dynamic = raw.target
    return KeyPress(
        key = (raw.key as? String).orEmpty(),
        targetTag = if (target != null) target.tagName as? String else null,
        isRepeat = raw.repeat == true,
    )
}
