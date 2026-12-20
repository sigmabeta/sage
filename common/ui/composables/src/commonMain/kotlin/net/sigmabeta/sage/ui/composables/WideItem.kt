package net.sigmabeta.sage.ui.composables

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment.Companion.CenterVertically
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import net.sigmabeta.sage.ui.composables.subs.CrossfadeImage
import net.sigmabeta.sage.ui.composables.subs.TintedText
import net.sigmabeta.sage.ui.composables.subs.rowSelected
import net.sigmabeta.sage.appcomm.ActionSink
import net.sigmabeta.sage.components.WideItemListModel
import net.sigmabeta.sage.images.ArtworkCorner

@Composable
fun WideItem(
    model: WideItemListModel,
    actionSink: ActionSink,
    modifier: Modifier,
    padding: PaddingValues,
) {
    val sourceInfo = model.sourceInfo
    val style = LocalSageRenderers.current.style

    val textColor = animateColorAsState(
        targetValue = if (model.active) {
            MaterialTheme.colorScheme.primary
        } else {
            MaterialTheme.colorScheme.onSurface
        },
        label = "WideItem.textColor",
    )
    // Snapped, not animated: animating FontWeight re-measures the text every frame.
    val fontWeight = if (model.active) FontWeight.Bold else null

    Row(
        modifier = modifier
            .listItemDebugOverlay("WideItem")
            .padding(padding)
            .padding(vertical = style.itemVerticalSpacing)
            .defaultMinSize(minWidth = 192.dp)
            .height(64.dp)
            .shadow(
                elevation = style.cardElevation,
                shape = RoundedCornerShape(style.wideItemCornerRadius),
            )
            .clickable { actionSink.sendAction(model.clickAction) }
            .rowSelected(model.active)
            .background(MaterialTheme.colorScheme.surfaceContainer)
    ) {
        Box(
            modifier = Modifier
                .fillMaxHeight()
                .aspectRatio(1.0f)
        ) {
            CrossfadeImage(
                sourceInfo = sourceInfo,
                imagePlaceholder = model.imagePlaceholder,
                contentDescription = null,
                modifier = Modifier.fillMaxSize().sharedImageElement(
                    sourceInfo = sourceInfo,
                    corner = ArtworkCorner.Rounded(style.wideItemCornerRadius.value.toInt()),
                    arrivingFrom = heroArtworkCorner(),
                ),
            )
        }

        TintedText(
            text = model.name,
            textAlign = TextAlign.Start,
            maxLines = 2,
            color = textColor,
            fontWeight = fontWeight,
            style = MaterialTheme.typography.titleMedium,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .padding(8.dp)
                .align(CenterVertically)
        )
    }
}
