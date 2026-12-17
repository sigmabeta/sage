package net.sigmabeta.sage.components

import net.sigmabeta.sage.appcomm.SageAction
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class NameCaptionValueActionListModelTest {
    private data object Run : SageAction()

    @Test
    fun `row defaults enable the button and hide the error`() {
        val model = NameCaptionValueActionListModel(
            dataId = 7L,
            name = "Build worker 1",
            caption = "Memory 4 GiB",
            value = "Free",
            buttonLabel = "Run",
            buttonAction = Run,
        )
        assertEquals(7L, model.dataId)
        assertEquals(ListModel.COLUMNS_ALL, model.columns)
        assertEquals(true, model.buttonEnabled)
        assertEquals("", model.error)
    }

    @Test
    fun `data id survives changed content and error`() {
        val model = NameCaptionValueActionListModel(
            dataId = 12L,
            name = "Build worker 1",
            caption = "Memory 4 GiB",
            value = "Free",
            buttonLabel = "Run",
            buttonAction = Run,
        )
        val changed = model.copy(
            name = "Build worker 2",
            value = "Busy",
            buttonLabel = "Stop",
            buttonEnabled = false,
            error = "The request was refused.",
        )
        assertEquals(12L, changed.dataId)
        assertEquals("Stop", changed.buttonLabel)
        assertEquals(false, changed.buttonEnabled)
        assertEquals("The request was refused.", changed.error)
    }

    @Test
    fun `row spans all columns`() {
        val model = NameCaptionValueActionListModel(
            dataId = 1L,
            name = "Runner",
            caption = "Caption",
            value = "Value",
            buttonLabel = "Go",
            buttonAction = SageAction.Noop,
        )
        assertTrue(model.columns == ListModel.COLUMNS_ALL)
    }
}
