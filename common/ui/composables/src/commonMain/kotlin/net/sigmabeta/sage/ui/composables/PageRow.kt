package net.sigmabeta.sage.ui.composables

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.clickable
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.DefaultShadowColor
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.shape
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import net.sigmabeta.sage.appcomm.ActionSink
import net.sigmabeta.sage.components.ImageNameCaptionListModel
import net.sigmabeta.sage.images.ArtworkCorner
import net.sigmabeta.sage.ui.composables.subs.CrossfadeImage
import net.sigmabeta.sage.ui.composables.subs.ElevatedPill
import net.sigmabeta.sage.ui.composables.subs.ElevatedRoundRect
import net.sigmabeta.sage.ui.composables.subs.Flasher
import net.sigmabeta.sage.ui.composables.subs.TintedText
import net.sigmabeta.sage.ui.composables.subs.rowSelected
import net.sigmabeta.sage.ui.composables.utils.FocusAreaShape
import net.sigmabeta.sage.ui.composables.utils.innerFocusPadding
import net.sigmabeta.sage.ui.composables.utils.nextPercentageFloat
import net.sigmabeta.sage.ui.composables.utils.outerFocusPadding
import kotlin.random.Random

private val NARROW_PAGE_SIZE = DpSize(width = 48.dp, height = 64.dp)
private val WIDE_PAGE_SIZE = DpSize(width = 60.dp, height = 80.dp)
private const val PAGE_CORNER_DP = 4
private val PAGE_ELEVATION = 4.dp

/** Compose draws a tinted shadow faintly, so an active page's rises until its colour can be seen. */
private val ACTIVE_PAGE_ELEVATION = 8.dp

/** Above and below the page: the room its shadow falls in. */
private val PAGE_VERTICAL_PADDING = 8.dp
private val PAGE_TEXT_SPACING = 12.dp
private val NAME_CAPTION_SPACING = 4.dp

private val LOADING_CAPTION_PILL_HEIGHT = 10.dp
private const val LOADING_PILL_MIN_PERCENT = 30
private const val LOADING_MAX_DELAY_MILLIS = 200

/**
 * [ImageNameCaptionListItem] for a model whose image is a page.
 *
 * The row does not clip itself to [FocusAreaShape] as the round row does, because that would cut an active page's
 * shadow. Only the highlight is clipped: [RowHighlight] draws it over the row.
 */
@Composable
internal fun PageNameCaptionListItem(
    model: ImageNameCaptionListModel,
    actionSink: ActionSink,
    modifier: Modifier,
    padding: PaddingValues,
) {
    val interactionSource = remember { MutableInteractionSource() }
    PageRowLayout(
        page = { pageModifier -> PageThumbnail(model, pageModifier) },
        contentPadding = padding.innerFocusPadding(),
        overlay = { RowHighlight(interactionSource) },
        modifier = modifier
            .listItemDebugOverlay("ImageNameCaptionListItem")
            .outerFocusPadding(padding)
            .clickable(interactionSource = interactionSource, indication = null) {
                actionSink.sendAction(model.clickAction)
            }
            .rowSelected(model.active)
            // What clipping the row would report, for the outline accessibility services draw around it.
            .semantics { shape = FocusAreaShape },
    ) {
        PageRowTexts(model)
    }
}

/** The loading placeholder of [PageNameCaptionListItem]: the same frame and height, with pills for the texts. */
@Composable
internal fun LoadingPageRow(
    seed: Long,
    modifier: Modifier,
    padding: PaddingValues,
) {
    val randomizer = Random(seed)
    val startDelay = randomizer.nextInt(LOADING_MAX_DELAY_MILLIS)
    val nameWidth = randomizer.nextPercentageFloat(minOutOfHundred = LOADING_PILL_MIN_PERCENT)
    val captionWidth = randomizer.nextPercentageFloat(minOutOfHundred = LOADING_PILL_MIN_PERCENT)

    PageRowLayout(
        page = { pageModifier ->
            ElevatedRoundRect(modifier = pageModifier, cornerRadius = PAGE_CORNER_DP.dp) {
                Flasher(startDelay = startDelay)
            }
        },
        contentPadding = padding.innerFocusPadding(),
        modifier = modifier.outerFocusPadding(padding),
    ) {
        LoadingLine(MaterialTheme.typography.titleMedium, LOADING_PILL_HEIGHT, nameWidth, startDelay)
        Spacer(modifier = Modifier.height(NAME_CAPTION_SPACING))
        LoadingLine(MaterialTheme.typography.bodySmall, LOADING_CAPTION_PILL_HEIGHT, captionWidth, startDelay)
    }
}

/**
 * A page beside a column of text, both vertically centred. The row measures its own width, inside its margins, to
 * pick the page's size. Its height is a minimum: large text makes the row taller and leaves the page as it is.
 */
@Composable
private fun PageRowLayout(
    page: @Composable (Modifier) -> Unit,
    contentPadding: PaddingValues,
    modifier: Modifier,
    overlay: @Composable BoxScope.() -> Unit = { },
    texts: @Composable ColumnScope.() -> Unit,
) {
    BoxWithConstraints(modifier = modifier.fillMaxWidth()) {
        val pageSize = if (maxWidth - contentPadding.horizontal() < WIDE_ROW_MIN_WIDTH) {
            NARROW_PAGE_SIZE
        } else {
            WIDE_PAGE_SIZE
        }
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .padding(contentPadding)
                .heightIn(min = pageSize.height + PAGE_VERTICAL_PADDING * 2)
                .padding(vertical = PAGE_VERTICAL_PADDING),
        ) {
            page(Modifier.size(pageSize))
            Spacer(modifier = Modifier.width(PAGE_TEXT_SPACING))
            Column(modifier = Modifier.weight(1f), content = texts)
        }
        overlay()
    }
}

@Composable
private fun PaddingValues.horizontal(): Dp {
    val layoutDirection = LocalLayoutDirection.current
    return calculateStartPadding(layoutDirection) + calculateEndPadding(layoutDirection)
}

/** The press, hover and focus highlight of [interactionSource], over the whole row and rounded like other rows'. */
@Composable
private fun BoxScope.RowHighlight(interactionSource: InteractionSource) {
    Box(
        modifier = Modifier
            .matchParentSize()
            .clip(FocusAreaShape)
            .indication(interactionSource, LocalIndication.current),
    )
}

@Composable
private fun PageThumbnail(model: ImageNameCaptionListModel, modifier: Modifier) {
    val shadowColor by animateColorAsState(
        targetValue = if (model.active) MaterialTheme.colorScheme.primary else DefaultShadowColor,
        label = "PageThumbnail.shadowColor",
    )
    ElevatedRoundRect(
        modifier = modifier,
        cornerRadius = PAGE_CORNER_DP.dp,
        elevation = if (model.active) ACTIVE_PAGE_ELEVATION else PAGE_ELEVATION,
        shadowColor = shadowColor,
    ) {
        CrossfadeImage(
            sourceInfo = model.sourceInfo,
            imagePlaceholder = model.imagePlaceholder,
            contentDescription = null,
            modifier = Modifier.sharedImageElement(
                sourceInfo = model.sourceInfo,
                corner = ArtworkCorner.Rounded(PAGE_CORNER_DP),
                arrivingFrom = heroArtworkCorner(),
            ),
        )
    }
}

@Composable
private fun PageRowTexts(model: ImageNameCaptionListModel) {
    val textColor = animateColorAsState(
        targetValue = if (model.active) {
            MaterialTheme.colorScheme.primary
        } else {
            MaterialTheme.colorScheme.onBackground
        },
        label = "PageNameCaptionListItem.textColor",
    )
    TintedText(
        text = model.name,
        style = MaterialTheme.typography.titleMedium,
        color = textColor,
        // Snapped, not animated: animating FontWeight re-measures the text every frame.
        fontWeight = if (model.active) FontWeight.Bold else null,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier.fillMaxWidth(),
    )
    Spacer(modifier = Modifier.height(NAME_CAPTION_SPACING))
    TintedText(
        text = model.caption,
        style = MaterialTheme.typography.bodySmall,
        color = textColor,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier.fillMaxWidth(),
    )
}

/** A pill in the space a line of [style] takes, so the placeholder is as tall as the row at any text size. */
@Composable
private fun LoadingLine(style: TextStyle, pillHeight: Dp, widthFraction: Float, startDelay: Int) {
    Box(
        contentAlignment = Alignment.CenterStart,
        modifier = Modifier
            .fillMaxWidth()
            .height(rememberMeasuredLineHeight(style)),
    ) {
        ElevatedPill(modifier = Modifier.height(pillHeight).fillMaxWidth(widthFraction)) {
            Flasher(startDelay = startDelay)
        }
    }
}
