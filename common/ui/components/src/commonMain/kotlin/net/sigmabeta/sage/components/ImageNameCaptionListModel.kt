package net.sigmabeta.sage.components

import net.sigmabeta.sage.appcomm.SageAction
import net.sigmabeta.sage.images.SourceInfo
import net.sigmabeta.sage.ui.Icon

/** A clickable row with an image, a name and a caption. [imageShape] picks the image's frame and the row's height. */
data class ImageNameCaptionListModel(
    override val dataId: Long,
    val name: String,
    val caption: String,
    val sourceInfo: SourceInfo,
    val imagePlaceholder: Icon,
    val actionableId: Long? = null,
    val clickAction: SageAction,
    val active: Boolean = false,
    val imageShape: RowImageShape = RowImageShape.CIRCLE,
) : ListModel() {
    override val columns = ListModel.COLUMNS_ALL

    // A page row is laid out differently, so a lazy list must not reuse one shape's layout for the other.
    override fun layoutId(): String = when (imageShape) {
        RowImageShape.CIRCLE -> super.layoutId()
        RowImageShape.PAGE -> "${super.layoutId()}.PAGE"
    }
}
