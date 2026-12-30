package net.sigmabeta.sage.ui.composables

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.clickable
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import net.sigmabeta.sage.appcomm.ActionSink
import net.sigmabeta.sage.appcomm.SageAction
import net.sigmabeta.sage.components.IconNameValueListModel
import net.sigmabeta.sage.ui.composables.subs.TintedText
import net.sigmabeta.sage.ui.composables.subs.rowSelected
import net.sigmabeta.sage.ui.composables.utils.FocusAreaShape
import net.sigmabeta.sage.ui.composables.utils.innerFocusPadding
import net.sigmabeta.sage.ui.composables.utils.outerFocusPadding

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
    val primaryColor = animateColorAsState(
        targetValue = if (model.active) {
            MaterialTheme.colorScheme.primary
        } else {
            MaterialTheme.colorScheme.onBackground
        },
        label = "IconNameValueListItem.primaryColor",
    )
    val valueColor = animateColorAsState(
        targetValue = if (model.active) {
            MaterialTheme.colorScheme.primary
        } else {
            MaterialTheme.colorScheme.onTertiaryContainer
        },
        label = "IconNameValueListItem.valueColor",
    )
    // Snapped, not animated: animating FontWeight re-measures the text every frame.
    val fontWeight = if (model.active) FontWeight.Bold else null
    val clickAction = model.clickAction
    val rowSemantics = if (clickAction is SageAction.Noop) {
        Modifier.semantics(mergeDescendants = true) { }
    } else {
        Modifier.clickable { actionSink.sendAction(clickAction) }
    }

    BoxWithConstraints(
        modifier = modifier
            .listItemDebugOverlay("IconNameValueListItem")
            .outerFocusPadding(padding)
            .fillMaxWidth()
            .wrapContentHeight()
            .clip(FocusAreaShape)
            .then(rowSemantics)
            .rowSelected(model.active),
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
                color = primaryColor,
                active = model.active,
                modifier = Modifier
                    .align(Alignment.CenterVertically)
                    .padding(start = 4.dp)
                    .padding(vertical = 12.dp),
            )

            Spacer(modifier = Modifier.width(12.dp))

            TintedText(
                text = model.name,
                style = MaterialTheme.typography.bodyMedium,
                color = primaryColor,
                fontWeight = fontWeight,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .weight(1f)
                    .align(Alignment.CenterVertically)
                    .padding(vertical = 16.dp),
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
