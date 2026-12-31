package net.sigmabeta.sage.components

import net.sigmabeta.sage.appcomm.SageAction
import net.sigmabeta.sage.images.SourceInfo
import net.sigmabeta.sage.ui.Icon
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals

class ImageNameCaptionListModelTest {
    private val row = ImageNameCaptionListModel(
        dataId = 1L,
        name = "Atlas of Europe",
        caption = "42 pages",
        sourceInfo = SourceInfo(null),
        imagePlaceholder = Icon.Library,
        clickAction = SageAction.Noop,
    )

    @Test
    fun `a row is round and keeps its layout id unless it asks for a page`() {
        assertEquals(RowImageShape.CIRCLE, row.imageShape)
        assertEquals("net.sigmabeta.sage.components.ImageNameCaptionListModel", row.layoutId())
    }

    @Test
    fun `a lazy list does not reuse a round row's layout for a page row`() {
        val page = row.copy(imageShape = RowImageShape.PAGE)
        assertNotEquals(row.layoutId(), page.layoutId())
        assertEquals(page.layoutId(), page.copy(dataId = 2L, name = "Atlas of Asia").layoutId())
    }
}
