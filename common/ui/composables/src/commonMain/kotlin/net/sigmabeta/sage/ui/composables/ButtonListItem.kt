package net.sigmabeta.sage.ui.composables

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import net.sigmabeta.sage.appcomm.ActionSink
import net.sigmabeta.sage.components.ButtonEmphasis
import net.sigmabeta.sage.components.ButtonListModel

/**
 * Renderer for a [ButtonListModel]: a full-width filled or outlined button, greyed out when
 * disabled. A click sends the model's `clickAction`; a disabled button sends nothing.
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
