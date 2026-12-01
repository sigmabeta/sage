package net.sigmabeta.sage.webshell

import kotlin.js.jsTypeOf
import kotlinx.browser.window
import org.w3c.dom.events.Event

/**
 * Calls [onBack] for every Escape press that [isBackKey] accepts, listening on `window`. Returns a
 * function that removes the listener.
 *
 * The press target is the innermost element of the event's composed path, so a text control inside a
 * shadow tree is seen as itself and not as its host. Input-method composition is read from
 * `isComposing`, with the legacy `keyCode` 229 as a fallback.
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
    val path: dynamic = if (jsTypeOf(raw.composedPath) == "function") raw.composedPath() else null
    val origin: dynamic = if (path != null && path.length > 0) path[0] else raw.target
    val tag: dynamic = if (origin != null) origin.tagName else null
    return KeyPress(
        key = (raw.key as? String).orEmpty(),
        targetTag = tag as? String,
        targetEditable = origin != null && origin.isContentEditable == true,
        composing = raw.isComposing == true || raw.keyCode == 229,
    )
}
