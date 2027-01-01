package net.sigmabeta.sage.ui.composables

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import net.sigmabeta.sage.ui.composables.subs.CrossfadeImage
import net.sigmabeta.sage.ui.composables.subs.ElevatedCircle
import net.sigmabeta.sage.ui.composables.utils.ImageSize
import net.sigmabeta.sage.appcomm.ActionSink
import net.sigmabeta.sage.appcomm.SageAction
import net.sigmabeta.sage.components.ImageNameCaptionListModel
import net.sigmabeta.sage.components.RowImageShape
import net.sigmabeta.sage.components.SearchResultListModel
import net.sigmabeta.sage.images.SourceInfo
import net.sigmabeta.sage.images.ArtworkCorner
import net.sigmabeta.sage.ui.Icon

/**
 * Renderer for an [ImageNameCaptionListModel]: a round image, or a page with a shadow for [RowImageShape.PAGE], then
 * the name over the caption.
 *
 * A page row is at least 80 dp tall with a 48 by 64 dp page, or 96 dp with a 60 by 80 dp page when the row is 600 dp
 * or wider inside its margins. When the row is active the page's shadow rises to 8 dp in `primary`, which reaches
 * past the row: a list needs its margins as content padding, or the outermost shadows are cut.
 */
@Composable
fun ImageNameCaptionListItem(
    model: ImageNameCaptionListModel,
    actionSink: ActionSink,
    modifier: Modifier,
    padding: PaddingValues,
) {
    if (model.imageShape == RowImageShape.PAGE) {
        PageNameCaptionListItem(model, actionSink, modifier, padding)
        return
    }

    ImageNameCaptionListItem(
        model.name,
        model.caption,
        model.sourceInfo,
        model.imagePlaceholder,
        model.clickAction,
        model.active,
        actionSink,
        modifier,
        padding,
        selected = model.active,
    )
}

@Composable
fun ImageNameCaptionListItem(
    model: SearchResultListModel,
    actionSink: ActionSink,
    modifier: Modifier,
    padding: PaddingValues,
) {
    ImageNameCaptionListItem(
        model.name,
        model.caption,
        model.sourceInfo,
        model.imagePlaceholder,
        model.clickAction,
        false,
        actionSink,
        modifier,
        padding,
        selected = null,
    )
}

@Composable
@Suppress("MagicNumber", "LongParameterList")
private fun ImageNameCaptionListItem(
    name: String,
    caption: String,
    sourceInfo: SourceInfo,
    imagePlaceholder: Icon,
    clickAction: SageAction,
    active: Boolean,
    actionSink: ActionSink,
    modifier: Modifier,
    padding: PaddingValues,
    selected: Boolean?,
) {
    val textColor = rowTextColor(active)

    NameRow(
        listItemName = "ImageNameCaptionListItem",
        clickAction = clickAction,
        actionSink = actionSink,
        selected = selected,
        modifier = modifier,
        padding = padding,
    ) {
        ElevatedCircle(
            modifier = Modifier
                .size(ImageSize.THUMBNAIL.size)
                .align(Alignment.CenterVertically),
        ) {
            CrossfadeImage(
                sourceInfo = sourceInfo,
                imagePlaceholder = imagePlaceholder,
                contentDescription = null,
                modifier = Modifier.sharedImageElement(
                    sourceInfo = sourceInfo,
                    corner = ArtworkCorner.Circle,
                    arrivingFrom = heroArtworkCorner(),
                ),
            )
        }

        Spacer(modifier = Modifier.width(8.dp))

        // Padded, not placed by baseline as NameOverCaption is.
        Column(modifier = Modifier.fillMaxWidth()) {
            RowNameText(name, textColor, active, Modifier.padding(top = 12.dp))
            Spacer(modifier = Modifier.height(NAME_CAPTION_SPACING))
            RowCaptionText(caption, textColor, Modifier.padding(bottom = 12.dp))
        }
    }
}
