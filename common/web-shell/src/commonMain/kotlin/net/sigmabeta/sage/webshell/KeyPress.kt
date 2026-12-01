package net.sigmabeta.sage.webshell

/**
 * What the Escape policy needs to know about a key press, read from the DOM event by the adapter.
 *
 * @property targetTag the tag name of the element the event really came from (the innermost one, so a
 *   control inside a shadow tree counts), or null when it is not an element.
 * @property targetEditable true for a content-editable element.
 * @property composing true while an input method is composing text; Escape then cancels the
 *   composition rather than meaning Back.
 */
data class KeyPress(
    val key: String,
    val targetTag: String?,
    val targetEditable: Boolean,
    val composing: Boolean,
)
