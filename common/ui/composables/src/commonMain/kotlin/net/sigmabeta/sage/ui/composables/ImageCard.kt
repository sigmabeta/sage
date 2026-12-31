package net.sigmabeta.sage.ui.composables

import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import kotlinx.collections.immutable.ImmutableList
import net.sigmabeta.sage.appcomm.ActionSink
import net.sigmabeta.sage.components.ImageCardLabel
import net.sigmabeta.sage.components.ImageCardListModel
import net.sigmabeta.sage.ui.composables.subs.CrossfadeImage

/**
 * Renderer for an [ImageCardListModel]: a whole picture at its own proportions, then the name,
 * its labels and its caption. The whole card is one button and one accessibility node; the picture
 * is decorative and the caption is exposed in full even when it is cut on screen.
 */
@Composable
fun ImageCard(
    model: ImageCardListModel,
    actionSink: ActionSink,
    modifier: Modifier,
    padding: PaddingValues,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val style = LocalSageRenderers.current.style
    val stateLayerShape = RoundedCornerShape(STATE_LAYER_CORNER)
    val clickAction = model.clickAction

    CardLayout(
        modifier = modifier
            .listItemDebugOverlay("ImageCard")
            .padding(padding)
            .fillMaxWidth()
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                role = Role.Button,
            ) { actionSink.sendAction(clickAction) },
        overlay = {
            Box(
                modifier = Modifier
                    .clip(stateLayerShape)
                    .indication(interactionSource, LocalIndication.current),
            )
        },
    ) {
        ImageCardContent(
            model = model,
            pictureShape = RoundedCornerShape(style.wideItemCornerRadius),
        )
    }
}

@Composable
private fun ImageCardContent(
    model: ImageCardListModel,
    pictureShape: RoundedCornerShape,
) {
    val alignment = if (model.onPanel) Alignment.Center else Alignment.TopCenter
    if (model.onPanel) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = PANEL_MIN_HEIGHT)
                .clip(pictureShape)
                .background(MaterialTheme.colorScheme.surfaceContainerHighest)
                .padding(PANEL_PADDING),
        ) {
            CardPicture(model = model, shape = pictureShape, alignment = alignment)
        }
    } else {
        CardPicture(model = model, shape = pictureShape, alignment = alignment)
    }

    Spacer(modifier = Modifier.height(NAME_GAP))

    Text(
        text = model.name,
        style = MaterialTheme.typography.titleMedium,
        color = MaterialTheme.colorScheme.onBackground,
        maxLines = 2,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier.fillMaxWidth(),
    )

    if (model.labels.isNotEmpty()) {
        Spacer(modifier = Modifier.height(TEXT_GAP))
        LabelRow(labels = model.labels)
    }

    if (model.caption.isNotEmpty()) {
        Spacer(modifier = Modifier.height(TEXT_GAP))
        Text(
            text = model.caption,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 4,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.fillMaxWidth(),
        )
    }

    Spacer(modifier = Modifier.height(CARD_BOTTOM_SPACING))
}

@Composable
private fun CardPicture(
    model: ImageCardListModel,
    shape: RoundedCornerShape,
    alignment: Alignment,
) {
    val naturalWidth = model.pictureWidthDp
    val widthCap = if (naturalWidth != null) Modifier.widthIn(max = naturalWidth.dp) else Modifier
    Box(
        modifier = Modifier
            .then(widthCap)
            .heightIn(max = MAX_PICTURE_HEIGHT)
            .aspectRatio(model.aspectRatio)
            .clip(shape)
            .border(width = PICTURE_EDGE, color = MaterialTheme.colorScheme.outlineVariant, shape = shape),
    ) {
        CrossfadeImage(
            sourceInfo = model.sourceInfo,
            imagePlaceholder = model.imagePlaceholder,
            contentDescription = null,
            modifier = Modifier.fillMaxSize(),
            alignment = alignment,
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LabelRow(labels: ImmutableList<ImageCardLabel>) {
    FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(TEXT_GAP),
        verticalArrangement = Arrangement.spacedBy(TEXT_GAP),
    ) {
        labels.forEach { label ->
            LabelTag(text = label.text, tone = label.tone)
        }
    }
}

/**
 * Lays the card out at its content's size and draws [overlay] in the expanded state-layer rect:
 * [STATE_LAYER_SIDE_OUTSET] past both sides, [STATE_LAYER_TOP_OUTSET] above the top, and
 * [STATE_LAYER_BOTTOM_OUTSET] below the last line (the bottom spacing is part of the content, so
 * the layer ends before the content's full bottom padding).
 */
@Composable
private fun CardLayout(
    modifier: Modifier,
    overlay: @Composable () -> Unit,
    content: @Composable () -> Unit,
) {
    Layout(
        modifier = modifier,
        content = {
            Column(modifier = Modifier.fillMaxWidth(), content = { content() })
            overlay()
        },
    ) { measurables, constraints ->
        val contentPlaceable = measurables[0].measure(constraints)
        val width = contentPlaceable.width
        val height = contentPlaceable.height
        val sideOutset = STATE_LAYER_SIDE_OUTSET.roundToPx()
        val topOutset = STATE_LAYER_TOP_OUTSET.roundToPx()
        val bottomGap = (CARD_BOTTOM_SPACING - STATE_LAYER_BOTTOM_OUTSET).roundToPx()
        val overlayWidth = (width + sideOutset * 2).coerceAtLeast(0)
        val overlayHeight = (height - bottomGap + topOutset).coerceAtLeast(0)
        val overlayPlaceable = measurables[1].measure(Constraints.fixed(overlayWidth, overlayHeight))
        layout(width, height) {
            contentPlaceable.placeRelative(0, 0)
            overlayPlaceable.placeRelative(-sideOutset, -topOutset)
        }
    }
}

private val MAX_PICTURE_HEIGHT = 560.dp
private val PANEL_MIN_HEIGHT = 96.dp
private val PANEL_PADDING = 8.dp
private val PICTURE_EDGE = 1.dp
private val NAME_GAP = 8.dp
private val TEXT_GAP = 4.dp
private val CARD_BOTTOM_SPACING = 16.dp
private val STATE_LAYER_CORNER = 12.dp
private val STATE_LAYER_SIDE_OUTSET = 4.dp
private val STATE_LAYER_TOP_OUTSET = 4.dp
private val STATE_LAYER_BOTTOM_OUTSET = 8.dp
