package net.sigmabeta.sage.ui.imageviewer

import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.PlainTooltip
import androidx.compose.material3.Text
import androidx.compose.material3.TooltipAnchorPosition
import androidx.compose.material3.TooltipBox
import androidx.compose.material3.TooltipDefaults
import androidx.compose.material3.rememberTooltipState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.semantics.semantics

/**
 * A plain Material tooltip on hover and on keyboard focus. It takes no focus or tap, and its text is hidden from
 * accessibility services so the control's own name is not read twice.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun CompareTooltip(
    text: String,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    TooltipBox(
        positionProvider = TooltipDefaults.rememberTooltipPositionProvider(TooltipAnchorPosition.Above),
        tooltip = {
            PlainTooltip {
                Text(text = text, modifier = Modifier.semantics { hideFromAccessibility() })
            }
        },
        state = rememberTooltipState(),
        modifier = modifier,
        focusable = false,
        enableUserInput = true,
        content = content,
    )
}
