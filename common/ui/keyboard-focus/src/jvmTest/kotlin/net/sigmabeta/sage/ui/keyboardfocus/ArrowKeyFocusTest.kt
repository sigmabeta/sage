package net.sigmabeta.sage.ui.keyboardfocus

import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.dp
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * Arrow keys move focus the way a D-pad does, and a press that cannot move focus is left for
 * whoever sits above.
 */
@OptIn(ExperimentalTestApi::class, ExperimentalComposeUiApi::class)
class ArrowKeyFocusTest {
    /** Three cells in a column; returns the names of the cells that took focus, in order, and what the parent saw. */
    private fun androidx.compose.ui.test.ComposeUiTest.pressInColumn(
        start: Int,
        keys: List<Key>,
    ): Pair<List<Int>, List<Key>> {
        val focused = mutableStateListOf<Int>()
        val reachedParent = mutableStateListOf<Key>()
        val requesters = List(3) { FocusRequester() }

        setContent {
            Column(
                Modifier
                    .onKeyEvent { event ->
                        if (event.type == KeyEventType.KeyDown) reachedParent += event.key
                        false
                    }
                    .arrowKeyFocus(),
            ) {
                repeat(3) { index ->
                    Box(
                        Modifier
                            .size(40.dp)
                            .focusRequester(requesters[index])
                            .onFocusChanged { if (it.isFocused) focused += index }
                            .focusable(),
                    )
                }
            }
        }
        runOnIdle { requesters[start].requestFocus() }
        keys.forEach { key -> onRoot().performKeyInput { pressKey(key) } }
        waitForIdle()
        return focused.toList() to reachedParent.toList()
    }

    @Test
    fun `down and up step through a column`() = runComposeUiTest {
        val (focused, _) = pressInColumn(0, listOf(Key.DirectionDown, Key.DirectionDown, Key.DirectionUp))

        assertEquals(listOf(0, 1, 2, 1), focused)
    }

    @Test
    fun `a press past the last cell moves nothing and is left unconsumed`() = runComposeUiTest {
        val (focused, reachedParent) = pressInColumn(2, listOf(Key.DirectionDown))

        assertEquals(listOf(2), focused)
        assertEquals(listOf(Key.DirectionDown), reachedParent)
    }

    @Test
    fun `a press past the first cell moves nothing and is left unconsumed`() = runComposeUiTest {
        val (focused, reachedParent) = pressInColumn(0, listOf(Key.DirectionUp))

        assertEquals(listOf(0), focused)
        assertEquals(listOf(Key.DirectionUp), reachedParent)
    }

    @Test
    fun `keys other than arrows are left alone`() = runComposeUiTest {
        val (focused, reachedParent) = pressInColumn(1, listOf(Key.Enter, Key.A))

        assertEquals(listOf(1), focused)
        assertEquals(listOf(Key.Enter, Key.A), reachedParent)
    }

    @Test
    fun `left and right step through a row`() = runComposeUiTest {
        val focused = mutableStateListOf<Int>()
        val requesters = List(3) { FocusRequester() }
        setContent {
            Row(Modifier.arrowKeyFocus()) {
                repeat(3) { index ->
                    Box(
                        Modifier
                            .size(40.dp)
                            .focusRequester(requesters[index])
                            .onFocusChanged { if (it.isFocused) focused += index }
                            .focusable(),
                    )
                }
            }
        }
        runOnIdle { requesters[0].requestFocus() }

        onRoot().performKeyInput { pressKey(Key.DirectionRight) }
        onRoot().performKeyInput { pressKey(Key.DirectionRight) }
        onRoot().performKeyInput { pressKey(Key.DirectionLeft) }
        waitForIdle()

        assertEquals(listOf(0, 1, 2, 1), focused.toList())
    }
}

/** Closed set: the four arrows map, nothing else does. */
class ArrowFocusDirectionTest {
    @Test
    fun `maps every arrow and nothing else`() {
        val expected = mapOf(
            Key.DirectionUp to androidx.compose.ui.focus.FocusDirection.Up,
            Key.DirectionDown to androidx.compose.ui.focus.FocusDirection.Down,
            Key.DirectionLeft to androidx.compose.ui.focus.FocusDirection.Left,
            Key.DirectionRight to androidx.compose.ui.focus.FocusDirection.Right,
            Key.Tab to null,
            Key.Enter to null,
            Key.Escape to null,
            Key.A to null,
        )
        expected.forEach { (key, direction) ->
            assertEquals(direction, arrowFocusDirection(key), "arrowFocusDirection($key)")
        }
    }
}
