package net.sigmabeta.sage.webshell

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class EscapeKeyTest {
    private fun press(key: String = "Escape", tag: String? = "div") = KeyPress(key, tag)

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
    fun `escape in a text input is left to the input`() {
        listOf("input", "INPUT", "textarea", "TEXTAREA").forEach {
            assertFalse(isBackKey(press(tag = it)), it)
        }
    }

    @Test
    fun `escape on any other element is back, a shadow host included`() {
        listOf("select", "button", "my-component", "body").forEach {
            assertTrue(isBackKey(press(tag = it)), it)
        }
    }

    @Test
    fun `a held Escape is one Back`() {
        assertFalse(isBackKey(press().copy(isRepeat = true)))
    }
}
