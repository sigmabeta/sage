package net.sigmabeta.sage.ui.composables

import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import net.sigmabeta.sage.appcomm.ActionSink
import net.sigmabeta.sage.appcomm.SageAction
import net.sigmabeta.sage.components.IconNameValueListModel
import net.sigmabeta.sage.ui.composables.subs.TintedText
import net.sigmabeta.sage.ui.composables.utils.innerFocusPadding

/**
 * Renderer for an [IconNameValueListModel]: a 24 dp leading glyph, a one-line name and an optional
 * trailing value text and/or toned value icon.
 *
 * The row is one click target that sends `clickAction`; with [SageAction.Noop] it is not clickable
 * (no ripple and no click semantics) while still exposing `active` as selected semantics. The row
 * merges its text and the value icon's content description into one accessibility node; the
 * leading glyph is decorative.
 */
@Composable
@Suppress("LongMethod")
fun IconNameValueListItem(
    model: IconNameValueListModel,
    actionSink: ActionSink,
    modifier: Modifier,
    padding: PaddingValues,
) {
    val textColor = rowTextColor(model.active)
    val valueColor = rowValueColor(model.active)
    val fontWeight = rowFontWeight(model.active)

    BoxWithConstraints(
        modifier = modifier.nameRowFrame(
            listItemName = "IconNameValueListItem",
            clickAction = model.clickAction,
            actionSink = actionSink,
            selected = model.active,
            padding = padding,
            inertWhenNoop = true,
        ),
    ) {
        val maxValueWidth = maxWidth * ROW_VALUE_MAX_WIDTH_FRACTION
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .wrapContentHeight()
                .padding(padding.innerFocusPadding()),
        ) {
            LeadingGlyph(
                glyph = model.leading,
                color = textColor,
                active = model.active,
                modifier = Modifier
                    .align(Alignment.CenterVertically)
                    .padding(start = 4.dp)
                    .padding(vertical = ACTION_ICON_VERTICAL_PADDING),
            )

            Spacer(modifier = Modifier.width(ACTION_ICON_LABEL_SPACING))

            TintedText(
                text = model.name,
                style = MaterialTheme.typography.bodyMedium,
                color = textColor,
                fontWeight = fontWeight,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .weight(1f)
                    .align(Alignment.CenterVertically)
                    .padding(vertical = ROW_TEXT_VERTICAL_PADDING),
            )

            if (model.value.isNotEmpty()) {
                Spacer(modifier = Modifier.width(8.dp))
                TintedText(
                    text = model.value,
                    textAlign = TextAlign.End,
                    style = MaterialTheme.typography.labelLarge,
                    color = valueColor,
                    fontWeight = fontWeight,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .widthIn(max = maxValueWidth)
                        .align(Alignment.CenterVertically)
                        .padding(end = if (model.valueIcon == null) 4.dp else 0.dp),
                )
            }

            model.valueIcon?.let { valueIcon ->
                Spacer(modifier = Modifier.width(8.dp))
                ValueIconView(
                    valueIcon = valueIcon,
                    modifier = Modifier
                        .align(Alignment.CenterVertically)
                        .padding(end = 4.dp),
                )
            }
        }
    }
}
