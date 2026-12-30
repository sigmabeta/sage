package net.sigmabeta.sage.ui.composables

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.unit.dp
import net.sigmabeta.sage.appcomm.ActionSink
import net.sigmabeta.sage.appcomm.SageAction
import net.sigmabeta.sage.components.SummaryLineListModel
import net.sigmabeta.sage.ui.composables.utils.FocusAreaShape
import net.sigmabeta.sage.ui.composables.utils.innerFocusPadding
import net.sigmabeta.sage.ui.composables.utils.outerFocusPadding

/**
 * Renderer for a [SummaryLineListModel]: a full-width `labelLarge` line that wraps without a line
 * limit. A line with a real [SummaryLineListModel.clickAction] is `primary` and clickable with
 * Button role and the model's click label; with [SageAction.Noop] it is plain
 * `onSurfaceVariant` text with no ripple or click semantics.
 */
@Composable
fun SummaryLine(
    model: SummaryLineListModel,
    actionSink: ActionSink,
    modifier: Modifier,
    padding: PaddingValues,
) {
    val clickAction = model.clickAction
    val clickable = clickAction !is SageAction.Noop
    val textColor = if (clickable) {
        MaterialTheme.colorScheme.primary
    } else {
        MaterialTheme.colorScheme.onSurfaceVariant
    }
    val interaction = if (clickable) {
        Modifier.clickable(
            onClickLabel = model.clickLabel,
            role = Role.Button,
        ) {
            actionSink.sendAction(clickAction)
        }
    } else {
        Modifier
    }

    Text(
        text = model.text,
        style = MaterialTheme.typography.labelLarge.copy(lineHeightStyle = SummaryLineHeightStyle),
        color = textColor,
        modifier = modifier
            .listItemDebugOverlay("SummaryLine")
            .outerFocusPadding(padding)
            .fillMaxWidth()
            .wrapContentHeight()
            .clip(FocusAreaShape)
            .then(interaction)
            .padding(padding.innerFocusPadding())
            .padding(vertical = SUMMARY_LINE_VERTICAL_PADDING),
    )
}

private val SummaryLineHeightStyle = LineHeightStyle(
    alignment = LineHeightStyle.Alignment.Center,
    trim = LineHeightStyle.Trim.None,
)

private val SUMMARY_LINE_VERTICAL_PADDING = 8.dp
