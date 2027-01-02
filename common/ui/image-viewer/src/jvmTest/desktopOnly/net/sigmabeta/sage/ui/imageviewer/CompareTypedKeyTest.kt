package net.sigmabeta.sage.ui.imageviewer

import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import kotlin.test.Test
import kotlin.test.assertEquals

/** A key event with the character it types, which a test's keyboard can't send. */
@OptIn(InternalComposeUiApi::class)
class CompareTypedKeyTest {
    @Test
    fun `a plus typed on any key zooms in`() = runCompareTest {
        open()
        val isTaken = ui.runOnIdle {
            CompareKeys(state).onKey(KeyEvent(Key.RightBracket, KeyEventType.KeyDown, codePoint = '+'.code))
        }
        settle()
        assertEquals(true, isTaken)
        assertEquals(1.25f, scale, absoluteTolerance = 0.001f)
    }
}
