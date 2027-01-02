package net.sigmabeta.sage.ui.composables

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.constrainHeight
import net.sigmabeta.sage.appcomm.ActionSink
import net.sigmabeta.sage.components.ButtonEmphasis
import net.sigmabeta.sage.components.ButtonListModel

/**
 * Renderer for a [ButtonListModel]: a full-width filled or outlined button, greyed out when
 * disabled. A click sends the model's `clickAction`; a disabled button sends nothing. The button
 * itself is as tall as the model's `rows` of one-row items, less the padding around it.
 */
@Composable
fun ButtonListItem(
    model: ButtonListModel,
    actionSink: ActionSink,
    modifier: Modifier,
    padding: PaddingValues,
) {
    val rowModifier = modifier
        .listItemDebugOverlay("ButtonListItem")
        .fillMaxWidth()
        .padding(padding)
        .padding(vertical = FORM_ROW_VERTICAL_PADDING)
        .buttonRows(
            rows = model.rows,
            gap = padding.calculateTopPadding() + padding.calculateBottomPadding() + FORM_ROW_VERTICAL_PADDING * 2,
        )
    val onClick = { actionSink.sendAction(model.clickAction) }
    when (model.emphasis) {
        ButtonEmphasis.PRIMARY -> Button(
            onClick = onClick,
            enabled = model.enabled,
            modifier = rowModifier,
        ) {
            Text(text = model.label)
        }

        ButtonEmphasis.SECONDARY -> OutlinedButton(
            onClick = onClick,
            enabled = model.enabled,
            modifier = rowModifier,
        ) {
            Text(text = model.label)
        }
    }
}

/**
 * Makes a button as tall as [rows] of its own one-row height, with [gap] between each two. The one-row
 * height is measured, so it has the touch target Material reserves and what a large font needs.
 */
private fun Modifier.buttonRows(rows: Int, gap: Dp): Modifier = if (rows == 1) {
    this
} else {
    layout { measurable, constraints ->
        val oneRow = measurable.minIntrinsicHeight(constraints.maxWidth)
        val height = constraints.constrainHeight(oneRow * rows + gap.roundToPx() * (rows - 1))
        val placeable = measurable.measure(constraints.copy(minHeight = height))
        layout(placeable.width, placeable.height) { placeable.place(0, 0) }
    }
}
