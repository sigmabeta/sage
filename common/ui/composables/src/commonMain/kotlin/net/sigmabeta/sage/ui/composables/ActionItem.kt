package net.sigmabeta.sage.ui.composables

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import net.sigmabeta.sage.ui.composables.subs.TintedText
import net.sigmabeta.sage.ui.composables.utils.FocusAreaShape
import net.sigmabeta.sage.ui.composables.utils.innerFocusPadding
import net.sigmabeta.sage.ui.composables.utils.outerFocusPadding
import net.sigmabeta.sage.appcomm.ActionSink
import net.sigmabeta.sage.components.CtaListModel
import net.sigmabeta.sage.ui.Icon
import net.sigmabeta.sage.ui.vector

private val ACTION_VALUE_SPACING = 8.dp

@Composable
fun ActionItem(
    model: CtaListModel,
    actionSink: ActionSink,
    modifier: Modifier,
    padding: PaddingValues,
) {
    val rowModifier = modifier
        .listItemDebugOverlay("ActionItem")
        .outerFocusPadding(padding)
        .fillMaxWidth()
        .wrapContentHeight()
        .clip(FocusAreaShape)
        .clickable(onClick = { actionSink.sendAction(model.clickAction) })
    val contentPadding = padding.innerFocusPadding()
    val value = model.value?.takeIf { it.isNotEmpty() }
    if (value == null) {
        Row(modifier = rowModifier.padding(contentPadding)) {
            ActionGlyph(model.icon)
            ActionSpacer()
            ActionName(model.name)
        }
    } else {
        ActionRowWithValue(model, value, rowModifier, contentPadding)
    }
}

@Composable
private fun ActionRowWithValue(
    model: CtaListModel,
    value: String,
    modifier: Modifier,
    contentPadding: PaddingValues,
) {
    BoxWithConstraints(modifier = modifier) {
        val maxValueWidth = maxWidth * ROW_VALUE_MAX_WIDTH_FRACTION
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .padding(contentPadding),
        ) {
            ActionGlyph(model.icon)
            ActionSpacer()
            ActionName(model.name, Modifier.weight(1f))
            Spacer(modifier = Modifier.width(ACTION_VALUE_SPACING))
            ActionValue(value, maxValueWidth)
        }
    }
}

@Composable
private fun RowScope.ActionGlyph(icon: Icon) {
    Icon(
        imageVector = icon.vector(),
        tint = MaterialTheme.colorScheme.primary,
        contentDescription = null,
        modifier = Modifier
            .align(Alignment.CenterVertically)
            .padding(vertical = ACTION_ICON_VERTICAL_PADDING),
    )
}

@Composable
private fun ActionSpacer() {
    Spacer(modifier = Modifier.width(ACTION_ICON_LABEL_SPACING))
}

@Composable
private fun ActionName(name: String, modifier: Modifier = Modifier) {
    Text(
        text = name,
        style = MaterialTheme.typography.titleMedium,
        color = MaterialTheme.colorScheme.primary,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = modifier.padding(
            top = ROW_TEXT_VERTICAL_PADDING,
            bottom = ROW_TEXT_VERTICAL_PADDING,
        ),
    )
}

@Composable
private fun ActionValue(value: String, maxWidth: Dp) {
    TintedText(
        text = value,
        textAlign = TextAlign.End,
        style = MaterialTheme.typography.labelLarge,
        color = rowValueColor(active = false),
        fontWeight = rowFontWeight(active = false),
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier.widthIn(max = maxWidth),
    )
}
