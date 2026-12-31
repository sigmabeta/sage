package net.sigmabeta.sage.ui.composables

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import net.sigmabeta.sage.components.LabelTone

/**
 * A short label in one of SAGE's three label tones: a `labelMedium` tag with 4 dp corners and a
 * minimum height of 24 dp. The card and the image viewer's panel share it.
 */
@Composable
fun LabelTag(
    text: String,
    tone: LabelTone,
    modifier: Modifier = Modifier,
) {
    val colors = labelTagColors(tone)
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .heightIn(min = LABEL_TAG_MIN_HEIGHT)
            .background(colors.container, LabelTagShape)
            .padding(horizontal = LABEL_TAG_SIDE_PADDING, vertical = LABEL_TAG_VERTICAL_PADDING),
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelMedium,
            color = colors.content,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

private data class LabelTagColors(val container: Color, val content: Color)

@Composable
private fun labelTagColors(tone: LabelTone): LabelTagColors = when (tone) {
    LabelTone.HIGHLIGHT -> LabelTagColors(
        container = MaterialTheme.colorScheme.primaryContainer,
        content = MaterialTheme.colorScheme.onPrimaryContainer,
    )

    LabelTone.NOTICE -> LabelTagColors(
        container = MaterialTheme.colorScheme.tertiaryContainer,
        content = MaterialTheme.colorScheme.onTertiaryContainer,
    )

    LabelTone.NEUTRAL -> LabelTagColors(
        container = MaterialTheme.colorScheme.surfaceContainerHighest,
        content = MaterialTheme.colorScheme.onSurface,
    )
}

private val LabelTagShape = RoundedCornerShape(4.dp)
private val LABEL_TAG_MIN_HEIGHT = 24.dp
private val LABEL_TAG_SIDE_PADDING = 8.dp
private val LABEL_TAG_VERTICAL_PADDING = 4.dp
