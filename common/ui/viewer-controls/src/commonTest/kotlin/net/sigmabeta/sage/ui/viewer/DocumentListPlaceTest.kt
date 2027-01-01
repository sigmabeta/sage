package net.sigmabeta.sage.ui.viewer

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class DocumentListPlaceTest {
    private val place = DocumentListPlace(listOf("a", "b", "c"), entryId = "b")

    @Test
    fun `it starts at any entry`() {
        assertEquals("b", place.focused)
        assertEquals(listOf("a", "b", "c"), place.openable)
    }

    @Test
    fun `it follows the strip to another entry`() {
        assertEquals("c", place.focusOn("c").focused)
    }

    @Test
    fun `an entry that isn't there doesn't move it`() {
        assertEquals("b", place.focusOn("gone").focused)
        assertEquals("b", place.skip("a").focusOn("a").focused)
    }

    @Test
    fun `skipping another entry leaves the reader where they are`() {
        val skipped = place.skip("c")

        assertEquals("b", skipped.focused)
        assertEquals(listOf("a", "b"), skipped.openable)
    }

    @Test
    fun `skipping the focused entry leaves no focus until the strip says where it went`() {
        val skipped = place.skip("b")

        assertNull(skipped.focused)
        assertEquals("c", skipped.focusOn("c").focused)
    }

    @Test
    fun `skipping every entry leaves nothing to open`() {
        assertEquals(emptyList(), place.skip("a").skip("b").skip("c").openable)
    }

    @Test
    fun `a changed list keeps the reader's entry and what was skipped`() {
        val changed = place.skip("a").withEntries(listOf("c", "a", "b", "d"))

        assertEquals("b", changed.focused)
        assertEquals(listOf("c", "b", "d"), changed.openable)
    }

    @Test
    fun `a start that can't be opened is focused once it can`() {
        val missing = DocumentListPlace(listOf("a", "c"), entryId = "b")

        assertNull(missing.focused)
        assertEquals("b", missing.withEntries(listOf("a", "b", "c")).focused)
    }

    @Test
    fun `a skipped entry that goes missing and comes back is still skipped`() {
        val back = place.skip("c").withEntries(listOf("a", "b")).withEntries(listOf("a", "b", "c"))

        assertEquals(listOf("a", "b"), back.openable)
    }
}
