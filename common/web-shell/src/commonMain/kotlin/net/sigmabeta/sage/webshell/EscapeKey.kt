package net.sigmabeta.sage.webshell

private val textInputTags = setOf("input", "textarea")

/**
 * True when [press] is an in-app Back: Escape, unless a text input is its target, so the field can
 * still clear or lose focus. Backspace is deliberately not Back: the browser uses it for URL
 * navigation and text editing needs it.
 */
fun isBackKey(press: KeyPress): Boolean =
    press.key == "Escape" && press.targetTag?.lowercase() !in textInputTags
