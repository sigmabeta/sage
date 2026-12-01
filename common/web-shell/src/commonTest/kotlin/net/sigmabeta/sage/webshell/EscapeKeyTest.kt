package net.sigmabeta.sage.webshell

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class EscapeKeyTest {
    private fun press(
        key: String = "Escape",
        tag: String? = "div",
        editable: Boolean = false,
        composing: Boolean = false,
    ) = KeyPress(key, tag, editable, composing)

    @Test
    fun `escape on a plain element is back`() {
        assertTrue(isBackKey(press()))
        assertTrue(isBackKey(press(tag = null)))
        assertTrue(isBackKey(press(tag = "canvas")))
    }

    @Test
    fun `other keys are never back, including backspace`() {
        assertFalse(isBackKey(press(key = "Backspace")))
        assertFalse(isBackKey(press(key = "Enter")))
        assertFalse(isBackKey(press(key = "escape")))
    }

    @Test
    fun `escape in a text control is left to the control`() {
        listOf("input", "INPUT", "textarea", "TEXTAREA", "select", "SELECT").forEach {
            assertFalse(isBackKey(press(tag = it)), it)
        }
    }

    @Test
    fun `escape in an editable region is left to the region`() {
        assertFalse(isBackKey(press(tag = "div", editable = true)))
    }

    @Test
    fun `escape while an input method is composing is left to the composition`() {
        assertFalse(isBackKey(press(composing = true)))
    }
}
