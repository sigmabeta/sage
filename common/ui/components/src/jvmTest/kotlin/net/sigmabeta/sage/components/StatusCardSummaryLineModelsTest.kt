package net.sigmabeta.sage.components

import net.sigmabeta.sage.appcomm.SageAction
import net.sigmabeta.sage.ui.Icon
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class StatusCardSummaryLineModelsTest {
    @Test
    fun `status card defaults and column span`() {
        val model = StatusCardListModel(
            dataId = 7L,
            name = "Reading lamp",
            leading = RowGlyph.Registry(Icon.Computer),
        )
        assertEquals(7L, model.dataId)
        assertEquals(1, model.columns)
        assertEquals("", model.caption)
        assertNull(model.statusIcon)
        assertEquals(SageAction.Noop, model.clickAction)
    }

    @Test
    fun `summary line defaults and column span`() {
        val model = SummaryLineListModel(dataId = 8L, text = "2 open")
        assertEquals(8L, model.dataId)
        assertEquals(ListModel.COLUMNS_ALL, model.columns)
        assertEquals(SageAction.Noop, model.clickAction)
        assertNull(model.clickLabel)
    }
}
