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
        .buttonRows(model.rows, padding)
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
 * Makes a button as tall as [rows] of its own one-row height, with the padding between each two: the
 * list's own [padding] and the form row's. The one-row height is measured, so it has the touch target
 * Material reserves and what a large font needs.
 */
private fun Modifier.buttonRows(rows: Int, padding: PaddingValues): Modifier = if (rows == 1) {
    this
} else {
    layout { measurable, constraints ->
        val oneRow = measurable.minIntrinsicHeight(constraints.maxWidth)
        // Each side is rounded by itself, as Modifier.padding does, or the sum is off by a pixel at some densities.
        val gap = padding.calculateTopPadding().roundToPx() + padding.calculateBottomPadding().roundToPx() +
            FORM_ROW_VERTICAL_PADDING.roundToPx() * 2
        val height = constraints.constrainHeight(oneRow * rows + gap * (rows - 1))
        val placeable = measurable.measure(constraints.copy(minHeight = height))
        layout(placeable.width, placeable.height) { placeable.place(0, 0) }
    }
}
