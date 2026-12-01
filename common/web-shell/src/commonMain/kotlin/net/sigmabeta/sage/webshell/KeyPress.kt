package net.sigmabeta.sage.webshell

/**
 * What the Escape policy needs to know about a key press, read from the DOM event by the adapter.
 *
 * @property targetTag the tag name of the event's target as a listener on `window` sees it, or null
 *   when that is not an element. A control inside a shadow tree therefore appears as its host.
 */
data class KeyPress(
    val key: String,
    val targetTag: String?,
)
