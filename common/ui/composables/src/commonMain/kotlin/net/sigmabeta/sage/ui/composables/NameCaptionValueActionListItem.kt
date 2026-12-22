package net.sigmabeta.sage.ui.composables

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import net.sigmabeta.sage.appcomm.ActionSink
import net.sigmabeta.sage.components.NameCaptionValueActionListModel

/** The row width at and above which the value sits beside the button instead of above it. */
private val WIDE_ROW_MIN_WIDTH = 600.dp
private val TRAILING_COLUMN_NARROW_VERTICAL_PADDING = 10.dp
private val TRAILING_COLUMN_WIDE_VERTICAL_PADDING = 8.dp
private val TRAILING_VALUE_BUTTON_SPACING = 4.dp
private val TRAILING_WIDE_VALUE_BUTTON_SPACING = 16.dp

/**
 * Renderer for a [NameCaptionValueActionListModel]: name, caption and status value with a trailing
 * outlined button and an optional error line under the row.
 *
 * The row measures its own width. Narrower than 600 dp the value sits above the button, end-aligned,
 * 4 dp apart, and the trailing column has 10 dp padding above and below. At 600 dp and wider the
 * value sits 16 dp before the button on one line, both vertically centred, with 8 dp vertical
 * padding. The row itself is not clickable: only the button sends the model's `buttonAction`, and
 * only when enabled. A blank error hides the error line.
 */
@Composable
fun NameCaptionValueActionListItem(
    model: NameCaptionValueActionListModel,
    actionSink: ActionSink,
    modifier: Modifier,
    padding: PaddingValues,
) {
    Column(
        modifier = modifier
            .listItemDebugOverlay("NameCaptionValueActionListItem")
            .fillMaxWidth()
            .padding(padding),
    ) {
        NameCaptionValueLayout(
            name = {
                MainText(text = model.name, style = MaterialTheme.typography.titleMedium, maxLines = 1)
            },
            caption = {
                MainText(text = model.caption, style = MaterialTheme.typography.bodySmall, maxLines = 2)
            },
            modifier = Modifier.fillMaxWidth(),
        ) { rowWidth, maxValueWidth ->
            if (rowWidth < WIDE_ROW_MIN_WIDTH) {
                NarrowTrailing(model = model, actionSink = actionSink, maxValueWidth = maxValueWidth)
            } else {
                WideTrailing(model = model, actionSink = actionSink, maxValueWidth = maxValueWidth)
            }
        }
        if (model.error.isNotBlank()) {
            ErrorLine(text = model.error)
        }
    }
}

/** The name or caption: [text] in the row's main colour across the width left of the trailing side. */
@Composable
private fun MainText(text: String, style: TextStyle, maxLines: Int) {
    Text(
        text = text,
        style = style,
        color = MaterialTheme.colorScheme.onBackground,
        maxLines = maxLines,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier.fillMaxWidth(),
    )
}

@Composable
private fun NarrowTrailing(
    model: NameCaptionValueActionListModel,
    actionSink: ActionSink,
    maxValueWidth: Dp,
) {
    Column(
        horizontalAlignment = Alignment.End,
        modifier = Modifier.padding(vertical = TRAILING_COLUMN_NARROW_VERTICAL_PADDING),
    ) {
        ValueText(model = model, maxWidth = maxValueWidth)
        Spacer(modifier = Modifier.height(TRAILING_VALUE_BUTTON_SPACING))
        ActionButton(model = model, actionSink = actionSink)
    }
}

@Composable
private fun WideTrailing(
    model: NameCaptionValueActionListModel,
    actionSink: ActionSink,
    maxValueWidth: Dp,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.padding(vertical = TRAILING_COLUMN_WIDE_VERTICAL_PADDING),
    ) {
        ValueText(model = model, maxWidth = maxValueWidth)
        Spacer(modifier = Modifier.width(TRAILING_WIDE_VALUE_BUTTON_SPACING))
        ActionButton(model = model, actionSink = actionSink)
    }
}

@Composable
private fun ErrorLine(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.error,
        maxLines = 2,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier
            .fillMaxWidth()
            .semantics { liveRegion = LiveRegionMode.Polite },
    )
}

@Composable
private fun ValueText(model: NameCaptionValueActionListModel, maxWidth: Dp) {
    Text(
        text = model.value,
        textAlign = TextAlign.End,
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.onTertiaryContainer,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier.widthIn(max = maxWidth),
    )
}

@Composable
private fun ActionButton(
    model: NameCaptionValueActionListModel,
    actionSink: ActionSink,
) {
    OutlinedButton(
        onClick = { actionSink.sendAction(model.buttonAction) },
        enabled = model.buttonEnabled,
        contentPadding = TRAILING_BUTTON_CONTENT_PADDING,
        modifier = Modifier.defaultMinSize(minWidth = MIN_TOUCH_TARGET, minHeight = MIN_TOUCH_TARGET),
    ) {
        Text(text = model.buttonLabel)
    }
}
