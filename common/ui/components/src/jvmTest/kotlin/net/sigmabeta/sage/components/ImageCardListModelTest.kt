package net.sigmabeta.sage.components

import kotlinx.collections.immutable.persistentListOf
import net.sigmabeta.sage.appcomm.SageAction
import net.sigmabeta.sage.images.SourceInfo
import net.sigmabeta.sage.ui.Icon
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class ImageCardListModelTest {
    @Test
    fun `an image card spans one column and starts plain`() {
        val model = ImageCardListModel(
            dataId = 1L,
            name = "Screen name",
            sourceInfo = SourceInfo("generated://screen"),
            imagePlaceholder = Icon.Album,
            aspectRatio = 0.5f,
            clickAction = SageAction.Noop,
        )

        assertEquals(1, model.columns)
        assertEquals("", model.caption)
        assertEquals(emptyList(), model.labels)
        assertNull(model.pictureWidthDp)
        assertEquals(false, model.onPanel)
        assertNull(model.pictureCrop)
    }

    @Test
    fun `an image card carries labels in their tones`() {
        val labels = persistentListOf(
            ImageCardLabel("Changed", LabelTone.HIGHLIGHT),
            ImageCardLabel("Phone size", LabelTone.NOTICE),
            ImageCardLabel("93% of Real size", LabelTone.NEUTRAL),
        )
        val model = ImageCardListModel(
            dataId = 2L,
            name = "Screen name",
            sourceInfo = SourceInfo("generated://screen"),
            imagePlaceholder = Icon.Album,
            aspectRatio = 0.5f,
            clickAction = SageAction.Noop,
            caption = "A caption",
            labels = labels,
            pictureWidthDp = 48f,
            onPanel = true,
        )

        assertEquals(labels, model.labels)
        assertEquals(LabelTone.entries.toSet(), labels.map { it.tone }.toSet())
        assertEquals(48f, model.pictureWidthDp)
        assertEquals(true, model.onPanel)
        assertNull(model.pictureCrop)

        val crop = ImageCrop(0.1f, 0.2f, 0.5f, 0.25f)
        assertEquals(crop, model.copy(pictureCrop = crop).pictureCrop)
    }
}
