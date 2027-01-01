package net.sigmabeta.sage.ui.library

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.DefaultShadowColor
import androidx.compose.ui.layout.layout
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.shape
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.offset
import net.sigmabeta.sage.appcomm.ActionSink
import net.sigmabeta.sage.appcomm.SageAction
import net.sigmabeta.sage.components.RowImageShape
import net.sigmabeta.sage.images.ArtworkCorner
import net.sigmabeta.sage.library.scan.LibraryScanChangeKind
import net.sigmabeta.sage.library.screens.ScanEntryListModel
import net.sigmabeta.sage.ui.SageComponentStringId
import net.sigmabeta.sage.ui.composables.LocalSageRenderers
import net.sigmabeta.sage.ui.composables.sharedImageElement
import net.sigmabeta.sage.ui.composables.subs.CrossfadeImage
import net.sigmabeta.sage.ui.composables.subs.ElevatedCircle
import net.sigmabeta.sage.ui.composables.subs.ElevatedRoundRect
import net.sigmabeta.sage.ui.composables.text
import net.sigmabeta.sage.ui.composables.utils.FocusAreaShape
import net.sigmabeta.sage.ui.vector
import net.sigmabeta.sage.ui.Icon as SageIcon

/**
 * Renders [ScanEntryListModel]: the entry's picture with a mark for what happened to it, over its name. The entry that
 * is all a finished scan changed lies across the card instead, with its name and caption beside the picture.
 *
 * The whole tile is one stop for a screen reader, with what happened as its state. Without an action it takes no tap
 * and lets one through to the card.
 */
@Composable
fun ScanEntryTile(
    model: ScanEntryListModel,
    actionSink: ActionSink,
    modifier: Modifier = Modifier,
    padding: PaddingValues = PaddingValues(),
) {
    val layout = LocalScanEntryLayout.current
    val interactionSource = remember { MutableInteractionSource() }
    val placing = if (layout.isSingle) {
        Modifier.fillMaxWidth().padding(horizontal = SINGLE_OUTER_MARGIN)
    } else {
        Modifier.width(layout.width)
    }
    Box(
        modifier = modifier
            .padding(padding)
            .then(placing)
            .entryStop(model, interactionSource, actionSink),
    ) {
        if (layout.isSingle) SingleEntry(model, layout) else UprightEntry(model, layout)
        EntryHighlight(interactionSource)
    }
}

@Composable
private fun Modifier.entryStop(
    model: ScanEntryListModel,
    interactionSource: MutableInteractionSource,
    actionSink: ActionSink,
): Modifier {
    val state = Modifier.semantics(mergeDescendants = true) {
        stateDescription = model.kindLabel
        // What clipping the tile would report, for the outline that accessibility services draw around it.
        shape = FocusAreaShape
    }
    if (model.clickAction is SageAction.Noop) return then(state)
    return clickable(
        interactionSource = interactionSource,
        // Drawn by EntryHighlight, as clipping the tile to its shape would cut the picture's shadow.
        indication = null,
        onClickLabel = SageComponentStringId.ACCY_OCL_SINGLE_LINE.text(model.name),
        role = Role.Button,
    ) { actionSink.sendAction(model.clickAction) }.then(state)
}

@Composable
private fun UprightEntry(model: ScanEntryListModel, layout: ScanEntryLayout) {
    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
        EntryPicture(model, layout)
        Spacer(modifier = Modifier.height(PICTURE_NAME_GAP))
        Text(
            text = model.name,
            style = MaterialTheme.typography.labelMedium,
            color = model.nameColor(),
            textAlign = TextAlign.Center,
            // Always the height of two, so that the card's stays the same.
            minLines = NAME_LINES,
            maxLines = NAME_LINES,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
private fun SingleEntry(model: ScanEntryListModel, layout: ScanEntryLayout) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth().padding(horizontal = CARD_PADDING - SINGLE_OUTER_MARGIN),
    ) {
        EntryPicture(model, layout)
        Spacer(modifier = Modifier.width(SINGLE_PICTURE_TEXT_GAP))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = model.name,
                style = MaterialTheme.typography.titleMedium,
                color = model.nameColor(),
                maxLines = SINGLE_NAME_LINES,
                overflow = TextOverflow.Ellipsis,
            )
            if (model.caption.isNotEmpty()) {
                Spacer(modifier = Modifier.height(SINGLE_NAME_CAPTION_GAP))
                Text(
                    text = model.caption,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    // The tile's state says the word already.
                    modifier = if (model.caption == model.kindLabel) {
                        Modifier.clearAndSetSemantics { }
                    } else {
                        Modifier
                    },
                )
            }
        }
    }
}

@Composable
private fun ScanEntryListModel.nameColor(): Color = if (kind == LibraryScanChangeKind.REMOVED) {
    MaterialTheme.colorScheme.onSurfaceVariant
} else {
    MaterialTheme.colorScheme.onSurface
}

/** The picture and its mark, in the height a page has whatever the shape, so that names line up. */
@Composable
private fun EntryPicture(model: ScanEntryListModel, layout: ScanEntryLayout) {
    val isPage = model.imageShape == RowImageShape.PAGE
    val size = if (isPage) layout.page else DpSize(layout.circle, layout.circle)
    Box(contentAlignment = Alignment.Center, modifier = Modifier.height(layout.page.height)) {
        Box(contentAlignment = Alignment.Center, modifier = Modifier.size(size)) {
            if (model.kind == LibraryScanChangeKind.REMOVED) {
                // Fading draws into a layer that cuts what is outside it, so the layer has room for the shadow.
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .requiredSize(size + DpSize(SHADOW_ROOM * 2, SHADOW_ROOM * 2))
                        .alpha(REMOVED_ALPHA),
                ) { RaisedPicture(model, size) }
            } else {
                RaisedPicture(model, size)
            }
            Mark(
                kind = model.kind,
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .offset(x = if (isPage) PAGE_MARK_SIDE else 0.dp, y = if (isPage) PAGE_MARK_BELOW else 0.dp),
            )
        }
    }
}

@Composable
private fun RaisedPicture(model: ScanEntryListModel, size: DpSize) {
    val motion = rememberScanCardMotion()
    val elevation by animateDpAsState(
        targetValue = if (model.newest) NEWEST_ELEVATION else ELEVATION,
        animationSpec = motion.change(),
        label = "ScanEntryTile.elevation",
    )
    val shadowColor by animateColorAsState(
        targetValue = if (model.newest) MaterialTheme.colorScheme.primary else DefaultShadowColor,
        animationSpec = motion.change(),
        label = "ScanEntryTile.shadowColor",
    )
    if (model.imageShape == RowImageShape.PAGE) {
        ElevatedRoundRect(
            modifier = Modifier.size(size),
            cornerRadius = PAGE_CORNER_DP.dp,
            elevation = elevation,
            shadowColor = shadowColor,
        ) { Picture(model, ArtworkCorner.Rounded(PAGE_CORNER_DP)) }
    } else {
        ElevatedCircle(
            modifier = Modifier.requiredSize(width = size.width + CIRCLE_MARGIN * 2, height = size.height),
            elevation = elevation,
            shadowColor = shadowColor,
        ) { Picture(model, ArtworkCorner.Circle) }
    }
}

@Composable
private fun Picture(model: ScanEntryListModel, corner: ArtworkCorner) {
    val heroCorner = LocalSageRenderers.current.style.heroCornerRadius.value.toInt()
    CrossfadeImage(
        sourceInfo = model.sourceInfo,
        imagePlaceholder = model.imagePlaceholder,
        contentDescription = null,
        modifier = Modifier.sharedImageElement(
            sourceInfo = model.sourceInfo,
            corner = corner,
            arrivingFrom = ArtworkCorner.Rounded(heroCorner),
        ),
    )
}

/** What happened to the entry, on the corner of its picture. The tile's state says it to a screen reader. */
@Composable
private fun Mark(kind: LibraryScanChangeKind, modifier: Modifier) {
    val colors = MaterialTheme.colorScheme
    val (icon, background, tint) = when (kind) {
        LibraryScanChangeKind.ADDED -> Triple(SageIcon.Plus, colors.primary, colors.onPrimary)
        LibraryScanChangeKind.UPDATED -> Triple(SageIcon.Refresh, colors.tertiary, colors.onTertiary)
        LibraryScanChangeKind.REMOVED -> Triple(SageIcon.Minus, colors.outline, colors.surface)
    }
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier.size(MARK_SIZE).background(background, CircleShape),
    ) {
        Icon(
            imageVector = icon.vector(),
            contentDescription = null,
            tint = tint,
            modifier = Modifier.size(MARK_ICON_SIZE),
        )
    }
}

/** The press, hover and focus highlight, over the tile and a little above and below it. */
@Composable
private fun BoxScope.EntryHighlight(interactionSource: InteractionSource) {
    Box(
        modifier = Modifier
            .matchParentSize()
            .layout { measurable, constraints ->
                val outset = HIGHLIGHT_OUTSET.roundToPx()
                val placeable = measurable.measure(constraints.offset(vertical = outset * 2))
                layout(constraints.maxWidth, constraints.maxHeight) { placeable.place(0, -outset) }
            }
            .clip(FocusAreaShape)
            .indication(interactionSource, LocalIndication.current),
    )
}

private const val NAME_LINES = 2
private const val SINGLE_NAME_LINES = 3
private const val PAGE_CORNER_DP = 4
private const val REMOVED_ALPHA = 0.45f
private val ELEVATION = 4.dp

/** Compose draws a tinted shadow faintly, so the newest entry's rises until its color can be seen. */
private val NEWEST_ELEVATION = 8.dp
private val SHADOW_ROOM = 16.dp

/** What [ElevatedCircle] keeps free on both sides. */
private val CIRCLE_MARGIN: Dp = 4.dp
private val PICTURE_NAME_GAP = 8.dp
private val MARK_SIZE = 20.dp
private val MARK_ICON_SIZE = 14.dp
private val PAGE_MARK_SIDE = 6.dp
private val PAGE_MARK_BELOW = 4.dp
private val HIGHLIGHT_OUTSET = 4.dp

/** Half of the card's margin, so that the highlight of a single entry ends between its picture and the card's edge. */
private val SINGLE_OUTER_MARGIN = 8.dp
private val SINGLE_PICTURE_TEXT_GAP = 16.dp
private val SINGLE_NAME_CAPTION_GAP = 4.dp
