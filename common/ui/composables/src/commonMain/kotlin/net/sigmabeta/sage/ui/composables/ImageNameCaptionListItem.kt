package net.sigmabeta.sage.ui.composables

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import net.sigmabeta.sage.ui.composables.subs.CrossfadeImage
import net.sigmabeta.sage.ui.composables.subs.ElevatedCircle
import net.sigmabeta.sage.ui.composables.subs.TintedText
import net.sigmabeta.sage.ui.composables.subs.rowSelected
import net.sigmabeta.sage.ui.composables.utils.FocusAreaShape
import net.sigmabeta.sage.ui.composables.utils.ImageSize
import net.sigmabeta.sage.ui.composables.utils.innerFocusPadding
import net.sigmabeta.sage.ui.composables.utils.outerFocusPadding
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
@Suppress("LongMethod", "MagicNumber", "LongParameterList")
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
    val textColor = animateColorAsState(
        targetValue = if (active) {
            MaterialTheme.colorScheme.primary
        } else {
            MaterialTheme.colorScheme.onBackground
        },
        label = "ImageNameCaptionListItem.textColor",
    )
    // Snapped, not animated: animating FontWeight re-measures the text every frame.
    val fontWeight = if (active) FontWeight.Bold else null

    Row(
        modifier = modifier
            .listItemDebugOverlay("ImageNameCaptionListItem")
            .outerFocusPadding(padding)
            .fillMaxWidth()
            .wrapContentHeight()
            .clip(FocusAreaShape)
            .clickable { actionSink.sendAction(clickAction) }
            .then(if (selected != null) Modifier.rowSelected(selected) else Modifier)
            .padding(padding.innerFocusPadding())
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

        Spacer(
            modifier = Modifier.width(8.dp)
        )

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .wrapContentHeight()
        ) {
            TintedText(
                text = name,
                style = MaterialTheme.typography.titleMedium,
                color = textColor,
                fontWeight = fontWeight,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 12.dp)
            )

            Spacer(
                modifier = Modifier.height(4.dp)
            )

            TintedText(
                text = caption,
                style = MaterialTheme.typography.bodySmall,
                color = textColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 12.dp)
            )
        }
    }
}
