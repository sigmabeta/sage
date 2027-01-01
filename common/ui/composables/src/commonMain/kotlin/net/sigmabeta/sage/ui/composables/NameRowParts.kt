package net.sigmabeta.sage.ui.composables

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.paddingFromBaseline
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import net.sigmabeta.sage.appcomm.ActionSink
import net.sigmabeta.sage.appcomm.SageAction
import net.sigmabeta.sage.ui.composables.subs.TintedText
import net.sigmabeta.sage.ui.composables.subs.rowSelected
import net.sigmabeta.sage.ui.composables.utils.FocusAreaShape
import net.sigmabeta.sage.ui.composables.utils.innerFocusPadding
import net.sigmabeta.sage.ui.composables.utils.outerFocusPadding

/** In `sp` so the baseline offsets grow with the text and the name never touches the row's top. */
private val NAME_BASELINE_FROM_TOP = 24.sp
private val CAPTION_BASELINE_FROM_BOTTOM = 12.sp

/**
 * A row with a name: [nameRowFrame] around a [Row] whose content starts at the list's margin.
 * [verticalPadding] is the room above and below the content, inside the click target.
 */
@Composable
internal fun NameRow(
    listItemName: String,
    clickAction: SageAction,
    actionSink: ActionSink,
    selected: Boolean?,
    modifier: Modifier,
    padding: PaddingValues,
    verticalPadding: Dp = 0.dp,
    content: @Composable RowScope.() -> Unit,
) {
    Row(
        modifier = modifier
            .nameRowFrame(listItemName, clickAction, actionSink, selected, padding)
            .padding(padding.innerFocusPadding())
            .padding(vertical = verticalPadding),
        content = content,
    )
}

/**
 * The outside of a row with a name: the full-width, rounded [clickTarget] that sends [clickAction].
 *
 * [selected] is exposed as selected semantics; `null` is for a row that has no active state. The row's content
 * still needs [innerFocusPadding] of the same [padding]. A row that measures its own width applies it itself, inside.
 */
@Composable
internal fun Modifier.nameRowFrame(
    listItemName: String,
    clickAction: SageAction,
    actionSink: ActionSink,
    selected: Boolean?,
    padding: PaddingValues,
): Modifier = this
    .listItemDebugOverlay(listItemName)
    .outerFocusPadding(padding)
    .fillMaxWidth()
    .wrapContentHeight()
    .clip(FocusAreaShape)
    .clickTarget(clickAction) { clickable { actionSink.sendAction(clickAction) } }
    .then(if (selected != null) Modifier.rowSelected(selected) else Modifier)

/**
 * Applies [clickable], which must make the element send [clickAction], unless that is [SageAction.Noop].
 *
 * An element with nothing to do has no ripple, focus stop or click semantics. It still merges its texts, so
 * accessibility services read it as one node either way.
 */
internal inline fun Modifier.clickTarget(clickAction: SageAction, clickable: Modifier.() -> Modifier): Modifier =
    if (clickAction is SageAction.Noop) semantics(mergeDescendants = true) { } else clickable()

/** The colour of a row's name, caption and leading icon. Read it while drawing, as [TintedText] does. */
@Composable
internal fun rowTextColor(active: Boolean): State<Color> = animateColorAsState(
    targetValue = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onBackground,
    label = "rowTextColor",
)

/** The colour of a row's trailing value text. Read it while drawing, as [TintedText] does. */
@Composable
internal fun rowValueColor(active: Boolean): State<Color> = animateColorAsState(
    targetValue = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onTertiaryContainer,
    label = "rowValueColor",
)

/** The weight of a row's name and value. Snapped, not animated: animating it re-measures the text every frame. */
internal fun rowFontWeight(active: Boolean): FontWeight? = if (active) FontWeight.Bold else null

/** A [RowNameText] above a [RowCaptionText], placed by their baselines. */
@Composable
internal fun NameOverCaption(
    name: String,
    caption: String,
    textColor: State<Color>,
    active: Boolean,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .wrapContentHeight(),
    ) {
        RowNameText(name, textColor, active, Modifier.nameBaseline())
        Spacer(modifier = Modifier.height(NAME_CAPTION_SPACING))
        RowCaptionText(caption, textColor, Modifier.captionBaseline())
    }
}

/** A row's one-line name. [modifier] places it inside the full width it takes. */
@Composable
internal fun RowNameText(text: String, color: State<Color>, active: Boolean, modifier: Modifier = Modifier) {
    TintedText(
        text = text,
        style = MaterialTheme.typography.titleMedium,
        color = color,
        fontWeight = rowFontWeight(active),
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier
            .fillMaxWidth()
            .then(modifier),
    )
}

/** A row's one-line caption. [modifier] places it inside the full width it takes. */
@Composable
internal fun RowCaptionText(text: String, color: State<Color>, modifier: Modifier = Modifier) {
    TintedText(
        text = text,
        style = MaterialTheme.typography.bodySmall,
        color = color,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier
            .fillMaxWidth()
            .then(modifier),
    )
}

internal fun Modifier.nameBaseline(): Modifier = paddingFromBaseline(top = NAME_BASELINE_FROM_TOP)

internal fun Modifier.captionBaseline(): Modifier = paddingFromBaseline(bottom = CAPTION_BASELINE_FROM_BOTTOM)
