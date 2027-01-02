package net.sigmabeta.sage.components

import net.sigmabeta.sage.appcomm.SageAction
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class FormListModelsTest {
    @Test
    fun `text field defaults`() {
        val model = TextFieldListModel(id = 7L, label = "Username", text = "demo")
        assertEquals(7L, model.dataId)
        assertEquals(ListModel.COLUMNS_ALL, model.columns)
        assertEquals(false, model.masked)
        assertEquals(true, model.enabled)
        assertEquals(false, model.submitOnDone)
        assertEquals(0, model.resetKey)
        assertEquals("", model.placeholder)
        assertEquals("", model.supportingText)
        assertEquals(false, model.isError)
    }

    @Test
    fun `button defaults`() {
        val model = ButtonListModel(
            label = "Continue",
            clickAction = SageAction.Noop,
            dataId = 12L,
        )
        assertEquals(12L, model.dataId)
        assertEquals(ListModel.COLUMNS_ALL, model.columns)
        assertEquals(true, model.enabled)
        assertEquals(ButtonEmphasis.PRIMARY, model.emphasis)
        assertEquals(1, model.rows)
    }

    @Test
    fun `a button is at least one row tall`() {
        listOf(0, -1).forEach { rows ->
            assertFailsWith<IllegalArgumentException> {
                ButtonListModel(label = "Continue", clickAction = SageAction.Noop, dataId = 12L, rows = rows)
            }
        }
    }

    @Test
    fun `button data id survives a changed label`() {
        val model = ButtonListModel(
            label = "Continue",
            clickAction = SageAction.Noop,
            dataId = 12L,
        )
        val changed = model.copy(label = "Working…")
        assertEquals(12L, changed.dataId)
        assertEquals("Working…", changed.label)
    }

    @Test
    fun `form message defaults`() {
        val model = FormMessageListModel(text = "A hint", dataId = 20L)
        assertEquals(20L, model.dataId)
        assertEquals(ListModel.COLUMNS_ALL, model.columns)
        assertEquals(FormMessageTone.INFO, model.tone)
    }

    @Test
    fun `model data ids and columns are explicit`() {
        val field = TextFieldListModel(id = 3L, label = "Password", text = "")
        val button = ButtonListModel(label = "Cancel", clickAction = SageAction.Noop, dataId = 4L)
        val message = FormMessageListModel(text = "Wrong password.", tone = FormMessageTone.ERROR, dataId = 5L)
        assertEquals(3L, field.dataId)
        assertEquals(4L, button.dataId)
        assertEquals(5L, message.dataId)
        assertTrue(listOf(field, button, message).all { it.columns == ListModel.COLUMNS_ALL })
    }
}
