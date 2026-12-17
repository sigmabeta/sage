package net.sigmabeta.sage.components

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class CodeBlockListModelTest {
    @Test
    fun `code block defaults`() {
        val model = CodeBlockListModel(text = "sudo dnf install git", dataId = 9L)
        assertEquals(9L, model.dataId)
        assertEquals(ListModel.COLUMNS_ALL, model.columns)
        assertEquals("", model.label)
    }

    @Test
    fun `code block data id survives changed text and label`() {
        val model = CodeBlockListModel(text = "git status", dataId = 14L, label = "Run")
        val changed = model.copy(text = "git status --short", label = "Status")
        assertEquals(14L, changed.dataId)
        assertEquals("git status --short", changed.text)
        assertEquals("Status", changed.label)
    }

    @Test
    fun `code block spans all columns`() {
        val model = CodeBlockListModel(text = "ls", dataId = 1L, label = "List")
        assertTrue(model.columns == ListModel.COLUMNS_ALL)
    }
}
