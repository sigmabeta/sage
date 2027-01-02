package net.sigmabeta.sage.ui.keyboardfocus

import androidx.compose.ui.input.key.Key
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TestTimeSource

/** Which key-downs are presses, with and without the platform saying which are repeats. */
class PedalPressesTest {
    private val time = TestTimeSource()
    private val presses = PedalPresses(time)

    @Test
    fun `a key that is down repeats`() {
        assertTrue(presses.down(Key.PageDown, isRepeat = null))
        repeat(100) {
            time += 500.milliseconds
            assertFalse(presses.down(Key.PageDown, isRepeat = null), "repeat $it")
        }
        presses.up(Key.PageDown)
        assertTrue(presses.down(Key.PageDown, isRepeat = null))
    }

    @Test
    fun `each key is held by itself`() {
        assertTrue(presses.down(Key.PageDown, isRepeat = null))
        assertTrue(presses.down(Key.PageUp, isRepeat = null))
        presses.up(Key.PageUp)
        assertFalse(presses.down(Key.PageDown, isRepeat = null))
    }

    @Test
    fun `a key whose key-up never came counts again once it no longer repeats`() {
        presses.down(Key.PageDown, isRepeat = null)
        time += 3.seconds
        assertTrue(presses.down(Key.PageDown, isRepeat = null))
    }

    @Test
    fun `forgetting lets a key count at once`() {
        presses.down(Key.PageDown, isRepeat = null)
        presses.forget()
        assertTrue(presses.down(Key.PageDown, isRepeat = null))
    }

    @Test
    fun `what the platform says goes first`() {
        assertFalse(presses.down(Key.PageDown, isRepeat = true), "held since before")
        assertTrue(presses.down(Key.PageDown, isRepeat = false), "its key-up was lost")
    }
}
