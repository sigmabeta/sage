package net.sigmabeta.sage.ui.composables

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import net.sigmabeta.sage.components.FormMessageListModel
import net.sigmabeta.sage.components.FormMessageTone

/**
 * Renderer for a [FormMessageListModel]: a hint, a heading or an error line. `HEADING` carries
 * heading semantics; `ERROR` is a polite live region announced when it appears. The row is not
 * clickable and sends no actions.
 */
@Composable
fun FormMessageListItem(
    model: FormMessageListModel,
    modifier: Modifier,
    padding: PaddingValues,
) {
    val rowModifier = modifier
        .listItemDebugOverlay("FormMessageListItem")
        .fillMaxWidth()
        .padding(padding)
        .padding(vertical = FORM_ROW_VERTICAL_PADDING)
        .then(
            when (model.tone) {
                FormMessageTone.HEADING -> Modifier.semantics { heading() }
                FormMessageTone.ERROR -> Modifier.semantics { liveRegion = LiveRegionMode.Polite }
                FormMessageTone.INFO -> Modifier
            },
        )
    Text(
        text = model.text,
        style = when (model.tone) {
            FormMessageTone.HEADING -> MaterialTheme.typography.titleMedium
            FormMessageTone.INFO, FormMessageTone.ERROR -> MaterialTheme.typography.bodyMedium
        },
        color = when (model.tone) {
            FormMessageTone.HEADING -> MaterialTheme.colorScheme.onSurface
            FormMessageTone.INFO -> MaterialTheme.colorScheme.onSurfaceVariant
            FormMessageTone.ERROR -> MaterialTheme.colorScheme.error
        },
        modifier = rowModifier,
    )
}
