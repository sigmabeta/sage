package net.sigmabeta.sage.webshell

/** What the reader last used on the page. */
enum class InputKind { NONE, TOUCH, MOUSE, KEY }

/** The kind of a DOM pointer event from its `pointerType`. A pen counts as touch; an unknown type as none. */
fun inputKindOf(pointerType: String?): InputKind = when (pointerType) {
    "touch", "pen" -> InputKind.TOUCH
    "mouse" -> InputKind.MOUSE
    else -> InputKind.NONE
}

/**
 * Whether [lastInput] may take the page fullscreen: a touch only. With a mouse or a keyboard the page stays
 * in its window, and the browser has a key of its own for fullscreen.
 */
fun grantsFullscreen(lastInput: InputKind): Boolean = lastInput == InputKind.TOUCH
