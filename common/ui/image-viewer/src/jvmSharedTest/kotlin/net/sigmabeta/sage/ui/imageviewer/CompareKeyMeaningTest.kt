package net.sigmabeta.sage.ui.imageviewer

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.key.Key
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class CompareKeyMeaningTest {
    private fun meaning(key: Key, shift: Boolean = false, onControl: Boolean = false, typed: Char? = null) =
        compareKeyMeaning(key, isShiftPressed = shift, isOnControl = onControl, codePoint = typed?.code ?: 0)

    private fun scroll(x: Float = 0f, y: Float = 0f, displays: Float = 0f) =
        CompareKeyMeaning.AsInViewer(KeyMeaning.Scroll(Offset(x, y), displays))

    @Test
    fun `every key of the table`() {
        val table = mapOf(
            Key.Spacebar to CompareKeyMeaning.Flip,
            Key.F to CompareKeyMeaning.Flip,
            Key.B to CompareKeyMeaning.ToggleBoth,
            Key.DirectionLeft to CompareKeyMeaning.AsInViewer(KeyMeaning.Move(-1)),
            Key.DirectionRight to CompareKeyMeaning.AsInViewer(KeyMeaning.Move(1)),
            Key.H to CompareKeyMeaning.ToggleHighlight,
            Key.Z to CompareKeyMeaning.ZoomToChange,
            Key.Plus to CompareKeyMeaning.ZoomBy(1.25f),
            Key.Equals to CompareKeyMeaning.ZoomBy(1.25f),
            Key.NumPadAdd to CompareKeyMeaning.ZoomBy(1.25f),
            Key.Minus to CompareKeyMeaning.ZoomBy(0.8f),
            Key.NumPadSubtract to CompareKeyMeaning.ZoomBy(0.8f),
            Key.Zero to CompareKeyMeaning.Fit,
            Key.NumPad0 to CompareKeyMeaning.Fit,
            Key.DirectionUp to scroll(y = 1f),
            Key.DirectionDown to scroll(y = -1f),
            Key.PageUp to scroll(displays = 0.9f),
            Key.PageDown to scroll(displays = -0.9f),
            Key.MoveHome to scroll(displays = Float.POSITIVE_INFINITY),
            Key.MoveEnd to scroll(displays = Float.NEGATIVE_INFINITY),
            Key.Escape to CompareKeyMeaning.AsInViewer(KeyMeaning.Close),
            Key.Back to CompareKeyMeaning.AsInViewer(KeyMeaning.Close),
        )
        table.forEach { (key, expected) -> assertEquals(expected, meaning(key), "$key") }
    }

    @Test
    fun `shift with an arrow pans, and with plus still zooms`() {
        assertEquals(scroll(x = 1f), meaning(Key.DirectionLeft, shift = true))
        assertEquals(scroll(x = -1f), meaning(Key.DirectionRight, shift = true))
        assertEquals(scroll(y = 1f), meaning(Key.DirectionUp, shift = true))
        assertEquals(scroll(y = -1f), meaning(Key.DirectionDown, shift = true))
        assertEquals(CompareKeyMeaning.ZoomBy(1.25f), meaning(Key.Equals, shift = true))
        assertEquals(CompareKeyMeaning.Flip, meaning(Key.Spacebar, shift = true))
    }

    @Test
    fun `plus and minus are what the keyboard types, wherever they are on it`() {
        val larger = CompareKeyMeaning.ZoomBy(1.25f)
        val smaller = CompareKeyMeaning.ZoomBy(0.8f)
        assertEquals(larger, meaning(Key.Equals, shift = true, typed = '+'))
        assertEquals(larger, meaning(Key.Equals, typed = '='))
        assertEquals(larger, meaning(Key.RightBracket, typed = '+'))
        assertEquals(larger, meaning(Key.B, typed = '+'))
        assertEquals(smaller, meaning(Key.Minus, typed = '-'))
        assertEquals(smaller, meaning(Key.Slash, typed = '-'))
        // A German keyboard has these where an English one has minus and plus.
        assertNull(meaning(Key.Minus, typed = '\u00DF'))
        assertNull(meaning(Key.Equals, typed = '\u00B4'))
    }

    @Test
    fun `the number pad and a key that types nothing go by the key`() {
        val larger = CompareKeyMeaning.ZoomBy(1.25f)
        assertEquals(larger, meaning(Key.NumPadAdd, typed = '+'))
        assertEquals(CompareKeyMeaning.ZoomBy(0.8f), meaning(Key.NumPadSubtract, typed = '-'))
        // Nothing, a control character, and what the desktop sends for no character.
        listOf(null, '\u0008', '\uFFFF').forEach { assertEquals(larger, meaning(Key.Equals, typed = it)) }
    }

    @Test
    fun `space belongs to a focused control, and F flips always`() {
        assertNull(meaning(Key.Spacebar, onControl = true))
        assertEquals(CompareKeyMeaning.Flip, meaning(Key.F, onControl = true))
    }

    @Test
    fun `other keys are the app's`() {
        listOf(Key.Enter, Key.NumPadEnter, Key.Tab, Key.S, Key.D, Key.T).forEach { assertNull(meaning(it), "$it") }
    }

    @Test
    fun `a notch of the wheel is one step, and a trackpad's pinch is as large as the fingers'`() {
        assertEquals(1.25f, wheelZoom(delta = -100f, notch = 100f), absoluteTolerance = 0.001f)
        // What browsers send for one notch.
        listOf(120f, 132f).forEach { assertEquals(0.8f, wheelZoom(it, notch = 100f), absoluteTolerance = 0.001f) }
        assertEquals(1f, wheelZoom(delta = 0f, notch = 100f))
        // A browser sends a pinch that enlarges by 2% as -100 times the logarithm of it.
        assertEquals(1.02f, wheelZoom(delta = -1.98f, notch = 100f), absoluteTolerance = 0.001f)
        // The steps of a pinch to twice the size add up to that.
        val pinch = generateSequence { -3.4657f }.take(20).fold(1f) { scale, delta -> scale * wheelZoom(delta, 100f) }
        assertEquals(2f, pinch, absoluteTolerance = 0.001f)
        assertTrue(wheelZoom(delta = -1f, notch = 1f) > 1f)
    }
}
