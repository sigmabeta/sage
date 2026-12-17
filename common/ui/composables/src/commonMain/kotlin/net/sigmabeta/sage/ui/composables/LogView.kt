package net.sigmabeta.sage.ui.composables

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp

/**
 * A growing monospace log that keeps its end in view.
 *
 * A `surfaceContainerLow` block with 12 dp corners and 12 dp padding, filling the height it is
 * given. The text is `bodySmall` size and line height in `FontFamily.Monospace` (`onSurface`),
 * selectable and wraps anywhere. It scrolls vertically and follows the end as [text] is appended.
 * An empty log still draws the block, so the pane does not jump when output starts.
 *
 * The view is not a live region (a build log would never stop announcing); [contentDescription]
 * names it for accessibility and is omitted from semantics when `null` or blank.
 */
@Composable
fun LogView(
    text: String,
    modifier: Modifier = Modifier,
    contentDescription: String? = null,
) {
    val scrollState = rememberScrollState()
    // maxValue changes after layout whenever appended output extends the scroll range, so keying
    // the effect on both restarts it once the new end exists.
    LaunchedEffect(text, scrollState.maxValue) {
        scrollState.scrollTo(scrollState.maxValue)
    }

    val descriptionModifier = if (contentDescription.isNullOrBlank()) {
        Modifier
    } else {
        Modifier.semantics { this.contentDescription = contentDescription }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .clip(RoundedCornerShape(12.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerLow)
            .then(descriptionModifier),
    ) {
        SelectionContainer {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(12.dp)
                    .verticalScroll(scrollState),
            ) {
                Text(
                    text = text,
                    style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                    color = MaterialTheme.colorScheme.onSurface,
                    softWrap = true,
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }
    }
}
