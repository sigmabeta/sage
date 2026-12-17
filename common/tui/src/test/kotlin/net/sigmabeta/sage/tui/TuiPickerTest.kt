package net.sigmabeta.sage.tui

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class TuiPickerTest {

    @Test
    fun `labels are numbered and followed by the cancel row`() {
        assertEquals(
            listOf("1. Alpha", "2. Beta", "← Cancel"),
            TuiPicker.labels(listOf("Alpha", "Beta"), { it }, "← Cancel"),
        )
        assertEquals(listOf("← Cancel"), TuiPicker.labels(emptyList<String>(), { it }, "← Cancel"))
    }

    @Test
    fun `duplicate item labels stay distinct through the ordinal prefix`() {
        val labels = TuiPicker.labels(listOf("same", "same"), { it }, "Cancel")

        assertEquals(listOf("1. same", "2. same", "Cancel"), labels)
        assertEquals("same", TuiPicker.resolve(listOf("same", "same"), labels[0], "Cancel"))
        assertEquals("second", TuiPicker.resolve(listOf("first", "second"), labels[1], "Cancel"))
    }

    @Test
    fun `a choice maps back to its item`() {
        val items = listOf("first", "second", "third")

        assertEquals("second", TuiPicker.resolve(items, "2. second", "← Cancel"))
        assertEquals("third", TuiPicker.resolve(items, "3. has. dots", "← Cancel"))
        assertEquals("a.b", TuiPicker.resolve(listOf("a.b"), "1. a.b", "← Cancel"))
    }

    @Test
    fun `cancel null and unknown choices return null`() {
        val items = listOf("first", "second")

        assertNull(TuiPicker.resolve(items, null, "← Cancel"))
        assertNull(TuiPicker.resolve(items, "← Cancel", "← Cancel"))
        assertNull(TuiPicker.resolve(items, "", "← Cancel"))
        assertNull(TuiPicker.resolve(items, "no dot", "← Cancel"))
        assertNull(TuiPicker.resolve(items, "x. first", "← Cancel"))
        assertNull(TuiPicker.resolve(items, "0. first", "← Cancel"))
        assertNull(TuiPicker.resolve(items, "3. third", "← Cancel"))
        assertNull(TuiPicker.resolve(emptyList(), "1. first", "← Cancel"))
    }
}
