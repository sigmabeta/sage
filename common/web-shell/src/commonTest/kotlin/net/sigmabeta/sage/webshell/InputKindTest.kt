package net.sigmabeta.sage.webshell

import kotlin.test.Test
import kotlin.test.assertEquals

class InputKindTest {
    @Test
    fun `a pointer's type says what kind of input it is`() {
        assertEquals(InputKind.TOUCH, inputKindOf("touch"))
        // A pen is laid on the display as a finger is.
        assertEquals(InputKind.TOUCH, inputKindOf("pen"))
        assertEquals(InputKind.MOUSE, inputKindOf("mouse"))
        assertEquals(InputKind.NONE, inputKindOf(""))
        assertEquals(InputKind.NONE, inputKindOf(null))
    }
}
