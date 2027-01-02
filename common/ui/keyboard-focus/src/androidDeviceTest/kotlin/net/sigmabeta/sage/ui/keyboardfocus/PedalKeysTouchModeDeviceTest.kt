package net.sigmabeta.sage.ui.keyboardfocus

import android.os.SystemClock
import android.view.KeyEvent
import android.view.View
import android.view.WindowInsets
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.click
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.test.filters.SdkSuppress
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.After
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Pedal keys in a window that was last touched, where buttons can't have focus. The keys are the system's own, sent
 * to the window as a keyboard's are, so they go through what Android does with a key in touch mode.
 */
@OptIn(ExperimentalTestApi::class)
class PedalKeysTouchModeDeviceTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val pressed = mutableListOf<PedalKey>()
    private var clicks = 0
    private var showButton by mutableStateOf(true)
    private var onPress by mutableStateOf<((PedalKey) -> Unit)?>({ pressed += it })
    private lateinit var view: View

    /** Whether the container or anything in it has focus. */
    private var isFocusInside = false

    @After
    fun leaveTouchMode() = instrumentation.setInTouchMode(false)

    private fun ComposeUiTest.show() {
        instrumentation.setInTouchMode(true)
        setContent {
            view = LocalView.current
            Column(Modifier.fillMaxSize().onFocusChanged { isFocusInside = it.hasFocus }.pedalKeys(onPress)) {
                BasicTextField(rememberTextFieldState(), Modifier.testTag("field"))
                if (showButton) Button(onClick = { clicks++ }, Modifier.testTag("button")) { Text("Go") }
            }
        }
        waitUntil("the window has no focus", TIMEOUT_MS) { view.hasWindowFocus() }
        waitForIdle()
        assertTrue(view.isInTouchMode, "not in touch mode")
    }

    private fun ComposeUiTest.press(keyCode: Int) {
        instrumentation.sendKeyDownUpSync(keyCode)
        waitForIdle()
    }

    @Test
    fun everyPedalKeyCountsInTouchMode() = runComposeUiTest {
        show()
        listOf(
            KeyEvent.KEYCODE_PAGE_DOWN,
            KeyEvent.KEYCODE_DPAD_RIGHT,
            KeyEvent.KEYCODE_PAGE_UP,
            KeyEvent.KEYCODE_DPAD_LEFT,
        ).forEach { keyCode ->
            // A key can end touch mode, and each of them must work as the first one after a touch.
            instrumentation.setInTouchMode(true)
            waitForIdle()
            press(keyCode)
        }
        assertEquals(listOf(PedalKey.FORWARD, PedalKey.FORWARD, PedalKey.BACK, PedalKey.BACK), pressed)
    }

    @Test
    fun aPressCountsAfterTheTappedButtonIsGone() = runComposeUiTest {
        show()
        onNodeWithTag("button").performTouchInput { click() }
        waitForIdle()
        assertEquals(1, clicks)
        showButton = false
        waitForIdle()
        press(KeyEvent.KEYCODE_PAGE_DOWN)
        assertEquals(listOf(PedalKey.FORWARD), pressed)
    }

    @Test
    fun aPressCountsWhenTurnedOnAgainWithNothingFocused() = runComposeUiTest {
        show()
        assertTrue(isFocusInside, "the container didn't take focus")
        onPress = null
        waitForIdle()
        assertFalse(isFocusInside, "something still has focus")
        onPress = { pressed += it }
        waitForIdle()
        assertTrue(isFocusInside, "the container didn't take focus again")
        press(KeyEvent.KEYCODE_PAGE_DOWN)
        assertEquals(listOf(PedalKey.FORWARD), pressed)
    }

    @Test
    fun aKeyTheSystemRepeatsCountsOnce() = runComposeUiTest {
        show()
        val downTime = SystemClock.uptimeMillis()
        fun send(action: Int, repeat: Int) = instrumentation.sendKeySync(
            KeyEvent(downTime, SystemClock.uptimeMillis(), action, KeyEvent.KEYCODE_PAGE_DOWN, repeat),
        )
        repeat(KEY_DOWNS) { send(KeyEvent.ACTION_DOWN, repeat = it) }
        send(KeyEvent.ACTION_UP, repeat = 0)
        waitForIdle()
        assertEquals(listOf(PedalKey.FORWARD), pressed)
    }

    @Test
    fun aKeyHeldSinceBeforePedalKeysWereOnDoesNotCount() = runComposeUiTest {
        onPress = null
        show()
        val downTime = SystemClock.uptimeMillis()
        fun send(action: Int, repeat: Int) = instrumentation.sendKeySync(
            KeyEvent(downTime, SystemClock.uptimeMillis(), action, KeyEvent.KEYCODE_PAGE_DOWN, repeat),
        )
        send(KeyEvent.ACTION_DOWN, repeat = 0)
        onPress = { pressed += it }
        waitForIdle()
        send(KeyEvent.ACTION_DOWN, repeat = 1)
        send(KeyEvent.ACTION_UP, repeat = 0)
        waitForIdle()
        assertEquals(emptyList(), pressed)
    }

    @Test
    @SdkSuppress(minSdkVersion = 30)
    fun takingFocusOpensNoKeyboard() = runComposeUiTest {
        show()
        press(KeyEvent.KEYCODE_PAGE_DOWN)
        assertEquals(1, pressed.size)
        // An on-screen keyboard takes a moment to come.
        SystemClock.sleep(KEYBOARD_MS)
        val isShown = runOnIdle { view.rootWindowInsets.isVisible(WindowInsets.Type.ime()) }
        assertFalse(isShown, "the on-screen keyboard is open")
    }

    private companion object {
        const val TIMEOUT_MS = 10_000L
        const val KEY_DOWNS = 5
        const val KEYBOARD_MS = 1_000L
    }
}
