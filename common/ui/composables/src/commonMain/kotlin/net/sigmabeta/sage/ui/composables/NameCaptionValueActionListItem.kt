package net.sigmabeta.sage.ui.composables

import androidx.compose.foundation.layout.BoxWithConstraints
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
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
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
private val MAIN_TO_TRAILING_SPACING = 8.dp
private val BUTTON_HORIZONTAL_CONTENT_PADDING = 12.dp
private val NAME_CAPTION_SPACING = 4.dp
private val MIN_TOUCH_TARGET = 48.dp
private const val MAX_VALUE_WIDTH_FRACTION = 0.45f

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
        BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
            val narrow = maxWidth < WIDE_ROW_MIN_WIDTH
            ActionRow(
                model = model,
                actionSink = actionSink,
                narrow = narrow,
                maxValueWidth = maxWidth * MAX_VALUE_WIDTH_FRACTION,
            )
        }
        if (model.error.isNotBlank()) {
            ErrorLine(text = model.error)
        }
    }
}

@Composable
private fun ActionRow(
    model: NameCaptionValueActionListModel,
    actionSink: ActionSink,
    narrow: Boolean,
    maxValueWidth: Dp,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .wrapContentHeight(),
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .wrapContentHeight(),
        ) {
            Text(
                text = model.name,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onBackground,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(modifier = Modifier.height(NAME_CAPTION_SPACING))
            Text(
                text = model.caption,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onBackground,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.fillMaxWidth(),
            )
        }
        Spacer(modifier = Modifier.width(MAIN_TO_TRAILING_SPACING))
        if (narrow) {
            NarrowTrailing(
                model = model,
                actionSink = actionSink,
                maxValueWidth = maxValueWidth,
            )
        } else {
            WideTrailing(
                model = model,
                actionSink = actionSink,
                maxValueWidth = maxValueWidth,
            )
        }
    }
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
        contentPadding = PaddingValues(
            horizontal = BUTTON_HORIZONTAL_CONTENT_PADDING,
            vertical = FORM_ROW_VERTICAL_PADDING,
        ),
        modifier = Modifier.defaultMinSize(minWidth = MIN_TOUCH_TARGET, minHeight = MIN_TOUCH_TARGET),
    ) {
        Text(text = model.buttonLabel)
    }
}
