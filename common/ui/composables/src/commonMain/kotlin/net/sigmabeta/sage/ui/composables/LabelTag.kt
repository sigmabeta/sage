package net.sigmabeta.sage.ui.composables

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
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
import kotlinx.collections.immutable.ImmutableList
import net.sigmabeta.sage.components.ImageCardLabel
import net.sigmabeta.sage.components.LabelTone

/**
 * A short label in one of SAGE's three label tones: a `labelMedium` tag with 4 dp corners and a
 * minimum height of 24 dp. [LabelRow] lays several out.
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

/**
 * [labels] as [LabelTag]s side by side, 4 dp apart, wrapped over several lines if need be. `ImageCard` draws its
 * labels with it, and an app gives it to the image viewer's panel.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun LabelRow(labels: ImmutableList<ImageCardLabel>, modifier: Modifier = Modifier) {
    FlowRow(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(LABEL_GAP),
        verticalArrangement = Arrangement.spacedBy(LABEL_GAP),
    ) {
        labels.forEach { label ->
            LabelTag(text = label.text, tone = label.tone)
        }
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
private val LABEL_GAP = 4.dp
private val LABEL_TAG_MIN_HEIGHT = 24.dp
private val LABEL_TAG_SIDE_PADDING = 8.dp
private val LABEL_TAG_VERTICAL_PADDING = 4.dp
