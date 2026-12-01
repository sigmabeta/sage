package net.sigmabeta.sage.webshell

private val textControlTags = setOf("input", "textarea", "select")

/**
 * True when [press] is an in-app Back: Escape, outside a text control, an editable region or an input
 * method composition. Backspace is deliberately not Back: the browser uses it for URL navigation and
 * text editing needs it.
 */
fun isBackKey(press: KeyPress): Boolean {
    val isEscape = press.key == "Escape" && !press.composing && !press.targetEditable
    return isEscape && press.targetTag?.lowercase() !in textControlTags
}
