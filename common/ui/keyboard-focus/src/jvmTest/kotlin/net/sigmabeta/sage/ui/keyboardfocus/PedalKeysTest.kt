package net.sigmabeta.sage.ui.keyboardfocus

import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Button
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.InputModeManager
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.WindowInfo
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotFocused
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.test.withKeyDown
import androidx.compose.ui.unit.dp
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

/** Pedal keys reach the app wherever focus is, once per press, and leave everything else as it was. */
@OptIn(ExperimentalTestApi::class)
class PedalKeysTest {
    private val pressed = mutableListOf<PedalKey>()

    /** Every key event that [pedalKeys] let through, as seen above it. */
    private val passed = mutableListOf<Pair<Key, KeyEventType>>()

    /** The cells that took focus, in order. */
    private val focused = mutableListOf<String>()

    private var onPress by mutableStateOf<((PedalKey) -> Unit)?>({ pressed += it })
    private var isWindowFocused by mutableStateOf(true)
    private var showButton by mutableStateOf(true)
    private var enableButton by mutableStateOf(true)
    private val volume = SliderState(value = 0.5f)

    /** While set, no key-up arrives, as when the window went away with the key held. */
    private var loseKeyUps = false
    private lateinit var inputMode: InputModeManager

    /** The UI under test: a button that can go or be disabled, a slider, and two cells. */
    private fun ComposeUiTest.show() {
        setContent {
            val window = LocalWindowInfo.current
            inputMode = LocalInputModeManager.current
            CompositionLocalProvider(LocalWindowInfo provides FakeWindow(window) { isWindowFocused }) {
                Column(
                    Modifier
                        .onPreviewKeyEvent { loseKeyUps && it.type == KeyEventType.KeyUp }
                        .onKeyEvent {
                            passed += it.key to it.type
                            false
                        }
                        .pedalKeys(onPress),
                ) {
                    if (showButton) {
                        Button(
                            onClick = {},
                            modifier = Modifier.testTag("button").reportFocus("button"),
                            enabled = enableButton,
                        ) {
                            Text("Go")
                        }
                    }
                    Slider(volume, { volume.value = it }, Modifier.testTag("slider").reportFocus("slider"))
                    Cell("first")
                    Cell("second")
                }
            }
        }
        // A device that was last touched gives buttons no focus.
        runOnIdle { inputMode.requestInputMode(InputMode.Keyboard) }
        waitForIdle()
    }

    private class FakeWindow(real: WindowInfo, private val focused: () -> Boolean) : WindowInfo by real {
        override val isWindowFocused: Boolean get() = focused()
    }

    private fun Modifier.reportFocus(name: String) = onFocusChanged { if (it.isFocused) focused += name }

    @Composable
    private fun Cell(name: String) =
        Box(Modifier.size(40.dp).testTag(name).reportFocus(name).background(Color.Gray).focusable())

    private fun ComposeUiTest.press(key: Key) {
        onRoot().performKeyInput { pressKey(key) }
        waitForIdle()
    }

    private fun ComposeUiTest.hold(key: Key, millis: Long) {
        onRoot().performKeyInput {
            keyDown(key)
            advanceEventTime(millis)
        }
        waitForIdle()
    }

    private fun ComposeUiTest.release(key: Key) {
        onRoot().performKeyInput { keyUp(key) }
        waitForIdle()
    }

    @Test
    fun `each of the four keys counts once with nothing focused`() = runComposeUiTest {
        show()
        listOf(Key.PageDown, Key.DirectionRight, Key.PageUp, Key.DirectionLeft).forEach { press(it) }
        assertEquals(listOf(PedalKey.FORWARD, PedalKey.FORWARD, PedalKey.BACK, PedalKey.BACK), pressed)
        assertEquals(emptyList(), focused)
        assertEquals(emptyList(), passed, "both key-down and key-up are consumed")
    }

    @Test
    fun `a press counts after the focused button was removed`() = runComposeUiTest {
        show()
        onNodeWithTag("button").requestFocus().assertIsFocused()
        showButton = false
        waitForIdle()
        press(Key.PageDown)
        assertEquals(listOf(PedalKey.FORWARD), pressed)
    }

    @Test
    fun `a press counts after the focused button was disabled`() = runComposeUiTest {
        show()
        onNodeWithTag("button").requestFocus().assertIsFocused()
        enableButton = false
        waitForIdle()
        press(Key.PageUp)
        assertEquals(listOf(PedalKey.BACK), pressed)
    }

    @Test
    fun `a press counts each time focus is lost`() = runComposeUiTest {
        show()
        repeat(3) {
            onNodeWithTag("button").requestFocus()
            showButton = false
            waitForIdle()
            press(Key.PageDown)
            showButton = true
            waitForIdle()
        }
        assertEquals(List(3) { PedalKey.FORWARD }, pressed)
    }

    @Test
    fun `a focused slider stays put while pedal keys are taken and moves when they are not`() = runComposeUiTest {
        show()
        onNodeWithTag("slider").requestFocus().assertIsFocused()
        listOf(Key.DirectionRight, Key.DirectionLeft, Key.PageDown, Key.PageUp).forEach { press(it) }
        assertEquals(0.5f, volume.value)
        assertEquals(4, pressed.size)

        onPress = null
        waitForIdle()
        onNodeWithTag("slider").assertIsFocused()
        press(Key.DirectionRight)
        assertNotEquals(0.5f, volume.value)
        assertEquals(4, pressed.size)
    }

    @Test
    fun `a focused element keeps focus when pedal keys are turned on`() = runComposeUiTest {
        onPress = null
        show()
        onNodeWithTag("first").requestFocus()
        onPress = { pressed += it }
        waitForIdle()
        onNodeWithTag("first").assertIsFocused()
        press(Key.PageDown)
        onNodeWithTag("first").assertIsFocused()
        assertEquals(listOf(PedalKey.FORWARD), pressed)
    }

    @Test
    fun `other keys pass through`() = runComposeUiTest {
        show()
        onNodeWithTag("first").requestFocus()
        listOf(Key.A, Key.DirectionDown).forEach { press(it) }
        assertTrue(passed.map { it.first }.containsAll(listOf(Key.A, Key.DirectionDown)), "$passed")
        assertEquals(emptyList(), pressed)
    }

    @Test
    fun `a held key counts once and the next press counts again`() = runComposeUiTest {
        show()
        hold(Key.PageDown, millis = 1_200)
        assertEquals(listOf(PedalKey.FORWARD), pressed)
        release(Key.PageDown)
        press(Key.PageDown)
        assertEquals(listOf(PedalKey.FORWARD, PedalKey.FORWARD), pressed)
    }

    @Test
    fun `a key held while the focused button goes counts once`() = runComposeUiTest {
        show()
        onNodeWithTag("button").requestFocus()
        hold(Key.PageDown, millis = 600)
        showButton = false
        waitForIdle()
        onRoot().performKeyInput { advanceEventTime(1_000) }
        assertEquals(listOf(PedalKey.FORWARD), pressed)
        release(Key.PageDown)
        press(Key.PageDown)
        assertEquals(2, pressed.size)
    }

    @Test
    fun `a key held since before pedal keys were on does not count`() = runComposeUiTest {
        onPress = null
        show()
        onNodeWithTag("first").requestFocus()
        hold(Key.PageDown, millis = 600)
        onPress = { pressed += it }
        waitForIdle()
        onRoot().performKeyInput { advanceEventTime(1_000) }
        assertEquals(emptyList(), pressed)
        release(Key.PageDown)
        press(Key.PageDown)
        assertEquals(listOf(PedalKey.FORWARD), pressed)
    }

    @Test
    fun `a press counts after the window was lost with the key held`() = runComposeUiTest {
        show()
        hold(Key.PageDown, millis = 100)
        loseKeyUps = true
        isWindowFocused = false
        waitForIdle()
        release(Key.PageDown)
        loseKeyUps = false
        isWindowFocused = true
        waitForIdle()
        press(Key.PageDown)
        assertEquals(listOf(PedalKey.FORWARD, PedalKey.FORWARD), pressed)
    }

    @Test
    fun `a press counts once the window has focus again`() = runComposeUiTest {
        isWindowFocused = false
        show()
        press(Key.PageDown)
        assertEquals(emptyList(), pressed, "focus was taken in a window that has none")
        isWindowFocused = true
        waitForIdle()
        press(Key.PageDown)
        assertEquals(listOf(PedalKey.FORWARD), pressed)
    }

    @Test
    fun `turned off it takes no key and gives its focus up`() = runComposeUiTest {
        show()
        press(Key.PageDown)
        onPress = null
        waitForIdle()
        listOf(Key.PageDown, Key.DirectionRight).forEach { press(it) }
        assertEquals(1, pressed.size)
        assertEquals(emptyList(), passed, "something still has focus")

        onNodeWithTag("first").requestFocus()
        press(Key.PageDown)
        assertEquals(listOf(Key.PageDown to KeyEventType.KeyDown, Key.PageDown to KeyEventType.KeyUp), passed)

        onPress = { pressed += it }
        waitForIdle()
        press(Key.PageDown)
        assertEquals(2, pressed.size)
    }

    @Test
    fun `the latest callback is called`() = runComposeUiTest {
        show()
        press(Key.PageDown)
        val later = mutableListOf<PedalKey>()
        onPress = { later += it }
        waitForIdle()
        press(Key.PageUp)
        assertEquals(listOf(PedalKey.FORWARD), pressed)
        assertEquals(listOf(PedalKey.BACK), later)
    }

    /** What takes focus over two rounds of Tab, then two of Shift-Tab. */
    private fun tabbedThrough(isOn: Boolean): List<String> {
        focused.clear()
        if (!isOn) onPress = null
        runComposeUiTest {
            show()
            repeat(TAB_PRESSES) { press(Key.Tab) }
            repeat(TAB_PRESSES) { onRoot().performKeyInput { withKeyDown(Key.ShiftLeft) { pressKey(Key.Tab) } } }
            waitForIdle()
        }
        return focused.toList()
    }

    @Test
    fun `tab walks through the content as it does without pedal keys`() {
        val withPedals = tabbedThrough(isOn = true)
        assertEquals(listOf("button", "slider", "first", "second", "button"), withPedals.take(5))
        assertEquals(tabbedThrough(isOn = false), withPedals)
    }

    @Test
    fun `taking focus draws nothing and focuses nothing in the content`() = runComposeUiTest {
        onPress = null
        show()
        val before = onRoot().captureToImage().toPixelMap().buffer
        onPress = { pressed += it }
        waitForIdle()
        press(Key.PageDown)
        assertEquals(1, pressed.size)
        assertTrue(before.contentEquals(onRoot().captureToImage().toPixelMap().buffer), "something was drawn")
        listOf("button", "slider", "first", "second").forEach { onNodeWithTag(it).assertIsNotFocused() }
    }

    private companion object {
        const val TAB_PRESSES = 8
    }
}

/** Closed set: the keys a pedal sends map, nothing else does. */
class PedalKeyTest {
    @Test
    fun `maps the keys a pedal sends and nothing else`() {
        val expected = mapOf(
            Key.PageDown to PedalKey.FORWARD,
            Key.DirectionRight to PedalKey.FORWARD,
            Key.PageUp to PedalKey.BACK,
            Key.DirectionLeft to PedalKey.BACK,
            Key.DirectionUp to null,
            Key.DirectionDown to null,
            Key.Spacebar to null,
            Key.Enter to null,
            Key.Tab to null,
            Key.A to null,
        )
        expected.forEach { (key, pedal) -> assertEquals(pedal, pedalKey(key), "pedalKey($key)") }
    }
}
