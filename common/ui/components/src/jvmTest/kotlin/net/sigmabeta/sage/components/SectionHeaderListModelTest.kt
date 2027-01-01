package net.sigmabeta.sage.components

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals

class SectionHeaderListModelTest {
    @Test
    fun `a heading made with only a title keeps the title's hash as its id`() {
        val title = "Setlists"
        assertEquals(title.hashCode().toLong(), SectionHeaderListModel(title = title).dataId)
    }

    @Test
    fun `a heading can have its own id`() {
        val header = SectionHeaderListModel(title = "Setlists", dataId = 42L)
        assertEquals(42L, header.dataId)
        assertNotEquals(SectionHeaderListModel(title = "Setlists").dataId, header.dataId)
    }
}
