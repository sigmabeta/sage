package net.sigmabeta.sage.webshell

/**
 * What the Escape policy needs to know about a key press, read from the DOM event by the adapter.
 *
 * @property targetTag the tag name of the event's target as a listener on `window` sees it, or null
 *   when that is not an element. A control inside a shadow tree therefore appears as its host.
 * @property isRepeat whether the key was already held down, so this belongs to an earlier press.
 */
data class KeyPress(
    val key: String,
    val targetTag: String?,
    val isRepeat: Boolean = false,
)
