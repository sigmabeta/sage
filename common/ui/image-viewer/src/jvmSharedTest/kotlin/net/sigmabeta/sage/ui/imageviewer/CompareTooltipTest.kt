package net.sigmabeta.sage.ui.imageviewer

import androidx.compose.ui.input.key.Key
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class CompareTooltipTest {
    @Test
    fun `keys are named by their letter or digit, and other keys have none`() {
        assertEquals("A", keyName(Key.A))
        assertEquals("F", keyName(Key.F))
        assertEquals("Z", keyName(Key.Z))
        assertEquals("0", keyName(Key.Zero))
        assertEquals("7", keyName(Key.Seven))
        assertEquals("9", keyName(Key.NumPad9))
        listOf(Key.Enter, Key.Spacebar, Key.DirectionLeft, Key.DirectionRight, Key.F11, null).forEach {
            assertNull(keyName(it), "$it")
        }
    }

    @Test
    fun `a tooltip names the control and its key, and no brackets without a key`() {
        assertEquals("Before (F)", controlTooltip("Before", keyName(Key.F)))
        assertEquals("Size (D)", controlTooltip("Size", keyName(Key.D)))
        assertEquals("Previous", controlTooltip("Previous", null))
    }
}
