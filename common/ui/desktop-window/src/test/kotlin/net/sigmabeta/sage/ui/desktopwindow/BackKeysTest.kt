package net.sigmabeta.sage.ui.desktopwindow

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The desktop window forwards only the keys in this table to the shared Back policy.
 *
 * The table is deliberately literal: Escape and Backspace are Back, and the non-back rows are the
 * keys most likely to be caught by an over-broad mapping (text editing, focus traversal, and
 * shortcuts that must keep their normal meaning).
 */
class BackKeyTableTest {
    private val expected: Map<Key, Boolean> = mapOf(
        Key.Escape to true,
        Key.Backspace to true,
        Key.Enter to false,
        Key.Tab to false,
        Key.Spacebar to false,
        Key.Delete to false,
        Key.DirectionLeft to false,
        Key.DirectionRight to false,
        Key.DirectionUp to false,
        Key.DirectionDown to false,
        Key.A to false,
        Key.F1 to false,
    )

    @Test
    fun `back key table maps Escape and Backspace and nothing else`() {
        expected.forEach { (key, isBack) ->
            assertEquals("isBackKey($key)", isBack, isBackKey(key))
        }
    }
}

/**
 * The window emits one Back signal per physical press. Auto-repeat is filtered by tracking held
 * keys, and losing focus must forget them: the KeyUp can arrive while another window has focus, so
 * without the reset the first press after refocus would be swallowed.
 */
class HeldBackKeysTest {
    @Test
    fun `auto-repeat is swallowed until the key is released`() {
        val held = HeldBackKeys()

        assertTrue(held.press(Key.Escape))
        assertFalse(held.press(Key.Escape))

        held.release(Key.Escape)

        assertTrue(held.press(Key.Escape))
    }

    @Test
    fun `losing focus forgets every held key`() {
        val held = HeldBackKeys()
        assertTrue(held.press(Key.Escape))
        assertTrue(held.press(Key.Backspace))

        held.onFocusChanged(isFocused = false)

        assertTrue("Escape must fire on the first press after refocus", held.press(Key.Escape))
        assertTrue("Backspace must fire on the first press after refocus", held.press(Key.Backspace))
    }

    @Test
    fun `gaining focus does not clear the held-key state`() {
        val held = HeldBackKeys()
        assertTrue(held.press(Key.Escape))

        held.onFocusChanged(isFocused = true)

        assertFalse("the key is still physically held", held.press(Key.Escape))
    }
}

// Building a key event without a platform event needs the internal constructor; tests only.
@OptIn(InternalComposeUiApi::class)
class BackKeyHandlerTest {
    private var backs = 0
    private val handler = BackKeyHandler { backs++ }

    private fun down(key: Key) = handler.onKeyEvent(KeyEvent(key, KeyEventType.KeyDown))

    private fun up(key: Key) = handler.onKeyEvent(KeyEvent(key, KeyEventType.KeyUp))

    @Test
    fun `a press fires once however long the key repeats`() {
        assertTrue(down(Key.Escape))
        assertTrue(down(Key.Escape))
        assertTrue(down(Key.Escape))
        assertTrue(up(Key.Escape))

        assertEquals(1, backs)
    }

    @Test
    fun `each press after a release fires again`() {
        down(Key.Backspace)
        up(Key.Backspace)
        down(Key.Backspace)
        up(Key.Backspace)

        assertEquals(2, backs)
    }

    @Test
    fun `other keys are not consumed and do not fire`() {
        assertFalse(down(Key.Enter))
        assertFalse(up(Key.Enter))
        assertFalse(down(Key.DirectionDown))

        assertEquals(0, backs)
    }

    @Test
    fun `the first Back after switching away mid-press fires`() {
        down(Key.Escape)
        assertEquals(1, backs)

        // The window loses focus while the key is down; the KeyUp goes to the other window.
        handler.onFocusChanged(isFocused = false)
        handler.onFocusChanged(isFocused = true)
        down(Key.Escape)

        assertEquals(2, backs)
    }

    @Test
    fun `a key held across a focus gain is still one press`() {
        down(Key.Escape)
        handler.onFocusChanged(isFocused = true)
        down(Key.Escape)

        assertEquals(1, backs)
    }
}

/**
 * The handler sits where the window's own key handler does: above the content, in the bubble
 * phase, so it only sees what the focused element did not consume.
 */
@OptIn(ExperimentalTestApi::class, ExperimentalComposeUiApi::class)
class BackKeyHandlerInContentTest {
    private fun androidx.compose.ui.test.ComposeUiTest.pressInTextField(text: String, key: Key): Int {
        var backs = 0
        val handler = BackKeyHandler { backs++ }
        val focus = FocusRequester()
        setContent {
            var value by remember { mutableStateOf(text) }
            Box(Modifier.onKeyEvent(handler::onKeyEvent)) {
                BasicTextField(
                    value = value,
                    onValueChange = { value = it },
                    modifier = Modifier.size(100.dp).focusRequester(focus),
                )
            }
        }
        runOnIdle { focus.requestFocus() }
        onRoot().performKeyInput { pressKey(key) }
        waitForIdle()
        return backs
    }

    @Test
    fun `Backspace edits a focused text field instead of going back`() = runComposeUiTest {
        assertEquals(0, pressInTextField("abc", Key.Backspace))
    }

    @Test
    fun `Backspace in an empty focused text field does not go back`() = runComposeUiTest {
        assertEquals(0, pressInTextField("", Key.Backspace))
    }

    @Test
    fun `Escape is not consumed by a text field, so it still goes back`() = runComposeUiTest {
        // Existing behaviour, kept: only Backspace is protected by the field, since Escape has no
        // editing meaning for it.
        assertEquals(1, pressInTextField("abc", Key.Escape))
    }
}
