package net.sigmabeta.sage.ui.composables

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import net.sigmabeta.sage.components.CodeBlockListModel

/**
 * Renderer for a [CodeBlockListModel]: selectable monospace text in a `surfaceContainer` block.
 *
 * The optional label sits 4 dp above the block in `labelMedium`/`onSurfaceVariant`. The text is
 * `bodyMedium` in `FontFamily.Monospace` (`onSurface`), keeps its line breaks, wraps anywhere and
 * never truncates or scrolls sideways. The row is not clickable and sends no actions.
 */
@Composable
fun CodeBlockListItem(
    model: CodeBlockListModel,
    modifier: Modifier,
    padding: PaddingValues,
) {
    Column(
        modifier = modifier
            .listItemDebugOverlay("CodeBlockListItem")
            .fillMaxWidth()
            .padding(padding)
            .padding(vertical = FORM_ROW_VERTICAL_PADDING),
    ) {
        if (model.label.isNotBlank()) {
            Text(
                text = model.label,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(modifier = Modifier.height(4.dp))
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(MaterialTheme.colorScheme.surfaceContainer)
                .padding(horizontal = 16.dp, vertical = 12.dp),
        ) {
            SelectionContainer {
                Text(
                    text = model.text,
                    style = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace),
                    color = MaterialTheme.colorScheme.onSurface,
                    softWrap = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}
