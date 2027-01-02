package net.sigmabeta.sage.ui.imageviewer

import androidx.compose.ui.input.key.Key
import java.awt.KeyboardFocusManager
import java.awt.event.KeyEvent
import javax.swing.JPanel
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals

/** Keys go through AWT's own focus manager, as a window's do. */
class DesktopKeyRepeatsTest {
    private val repeats = DesktopKeyRepeats()
    private val component = JPanel()

    @BeforeTest
    fun start() = repeats.start()

    @AfterTest
    fun stop() = repeats.stop()

    private fun send(id: Int, keyCode: Int = KeyEvent.VK_ENTER, location: Int = KeyEvent.KEY_LOCATION_STANDARD) {
        val event = KeyEvent(component, id, 0L, 0, keyCode, KeyEvent.CHAR_UNDEFINED, location)
        KeyboardFocusManager.getCurrentKeyboardFocusManager().dispatchEvent(event)
    }

    private fun isRepeat(keyCode: Int = KeyEvent.VK_ENTER, location: Int = KeyEvent.KEY_LOCATION_STANDARD): Boolean {
        send(KeyEvent.KEY_PRESSED, keyCode, location)
        return repeats.isRepeat(rawKeyEvent(Key.Enter, isDown = true, isRepeat = false))
    }

    @Test
    fun `a key that goes down again is a repeat until it was released`() {
        assertEquals(listOf(false, true, true), List(3) { isRepeat() })
        send(KeyEvent.KEY_RELEASED)
        assertEquals(listOf(false, true), List(2) { isRepeat() })
    }

    @Test
    fun `each key is held for itself, also where two share a code`() {
        isRepeat()
        assertEquals(false, isRepeat(KeyEvent.VK_DOWN))
        assertEquals(false, isRepeat(location = KeyEvent.KEY_LOCATION_NUMPAD))
        send(KeyEvent.KEY_RELEASED, KeyEvent.VK_DOWN)
        assertEquals(true, isRepeat())
    }

    @Test
    fun `nothing is held once another app has the focus`() {
        isRepeat()
        repeats.forgetHeld()
        assertEquals(false, isRepeat())
    }

    @Test
    fun `nothing is watched after it stopped`() {
        isRepeat()
        repeats.stop()
        send(KeyEvent.KEY_RELEASED)
        repeats.start()
        assertEquals(true, isRepeat())
    }
}
