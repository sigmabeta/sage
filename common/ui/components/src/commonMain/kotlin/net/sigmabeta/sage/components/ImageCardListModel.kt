package net.sigmabeta.sage.components

import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf
import net.sigmabeta.sage.appcomm.SageAction
import net.sigmabeta.sage.images.SourceInfo
import net.sigmabeta.sage.ui.Icon

/**
 * A whole picture card: the picture at its own proportions, a name, optional labels and a caption.
 *
 * [aspectRatio] is the picture frame's width / height. The renderer sizes the frame before the image
 * loads, so the list never jumps. [pictureWidthDp] is the picture's real width in dp; the frame never
 * grows past it. With [onPanel] the picture is centred on a panel and never grows past its real size.
 * [pictureCrop] shows only that part of the picture in the frame; null shows the whole picture.
 */
data class ImageCardListModel(
    override val dataId: Long,
    val name: String,
    val sourceInfo: SourceInfo,
    val imagePlaceholder: Icon,
    val aspectRatio: Float,
    val clickAction: SageAction,
    val caption: String = "",
    val labels: ImmutableList<ImageCardLabel> = persistentListOf(),
    val pictureWidthDp: Float? = null,
    val onPanel: Boolean = false,
    val pictureCrop: ImageCrop? = null,
) : ListModel() {
    override val columns = 1
}
