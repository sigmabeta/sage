package net.sigmabeta.sage.ui.imageviewer

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.input.key.Key
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class KeyMeaningTest {
    private fun scrolled(key: Key, shift: Boolean = false): Offset {
        val meaning = keyMeaning(key, shift) as KeyMeaning.Scroll
        return meaning.distance(display = Size(400f, 1000f), step = 50f)
    }

    @Test
    fun `left and right move`() {
        assertEquals(KeyMeaning.Move(-1), keyMeaning(Key.DirectionLeft, isShiftPressed = false))
        assertEquals(KeyMeaning.Move(1), keyMeaning(Key.DirectionRight, isShiftPressed = false))
    }

    @Test
    fun `the other movement keys scroll`() {
        assertEquals(Offset(0f, 50f), scrolled(Key.DirectionUp))
        assertEquals(Offset(0f, -50f), scrolled(Key.DirectionDown))
        assertEquals(Offset(0f, 900f), scrolled(Key.PageUp))
        assertEquals(Offset(0f, -900f), scrolled(Key.PageDown))
        assertEquals(Offset(0f, -900f), scrolled(Key.Spacebar))
        assertEquals(Offset(0f, 900f), scrolled(Key.Spacebar, shift = true))
        assertEquals(Offset(0f, Float.POSITIVE_INFINITY), scrolled(Key.MoveHome))
        assertEquals(Offset(0f, Float.NEGATIVE_INFINITY), scrolled(Key.MoveEnd))
    }

    @Test
    fun `shift with an arrow pans`() {
        assertEquals(Offset(50f, 0f), scrolled(Key.DirectionLeft, shift = true))
        assertEquals(Offset(-50f, 0f), scrolled(Key.DirectionRight, shift = true))
        assertEquals(Offset(0f, 50f), scrolled(Key.DirectionUp, shift = true))
        assertEquals(Offset(0f, -50f), scrolled(Key.DirectionDown, shift = true))
    }

    @Test
    fun `enter toggles the controls, and escape and back close`() {
        assertEquals(KeyMeaning.ToggleControls, keyMeaning(Key.Enter, isShiftPressed = false))
        assertEquals(KeyMeaning.ToggleControls, keyMeaning(Key.NumPadEnter, isShiftPressed = false))
        assertEquals(KeyMeaning.Close, keyMeaning(Key.Escape, isShiftPressed = false))
        assertEquals(KeyMeaning.Close, keyMeaning(Key.Back, isShiftPressed = false))
    }

    @Test
    fun `any other key is left alone`() {
        listOf(Key.Tab, Key.A, Key.F11).forEach { assertNull(keyMeaning(it, isShiftPressed = false)) }
    }
}
