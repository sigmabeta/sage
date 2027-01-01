package net.sigmabeta.sage.ui.composables

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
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
import net.sigmabeta.sage.components.ImageNameListModel
import net.sigmabeta.sage.images.ArtworkCorner
import net.sigmabeta.sage.images.SourceInfo
import net.sigmabeta.sage.ui.Icon

@Composable
fun ImageNameListItem(
    model: ImageNameListModel,
    actionSink: ActionSink,
    modifier: Modifier,
    padding: PaddingValues,
) {
    ImageNameListItem(
        model.name,
        model.sourceInfo,
        model.imagePlaceholder,
        model.clickAction,
        model.active,
        actionSink,
        modifier,
        padding,
    )
}

@Composable
@Suppress("MagicNumber", "LongParameterList")
fun ImageNameListItem(
    name: String,
    sourceInfo: SourceInfo,
    imagePlaceholder: Icon,
    clickAction: SageAction,
    active: Boolean,
    actionSink: ActionSink,
    modifier: Modifier,
    padding: PaddingValues,
) {
    NameRow(
        listItemName = "ImageNameListItem",
        clickAction = clickAction,
        actionSink = actionSink,
        selected = active,
        modifier = modifier,
        padding = padding,
        verticalPadding = 4.dp,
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

        RowNameText(name, rowTextColor(active), active, Modifier.align(Alignment.CenterVertically))
    }
}
