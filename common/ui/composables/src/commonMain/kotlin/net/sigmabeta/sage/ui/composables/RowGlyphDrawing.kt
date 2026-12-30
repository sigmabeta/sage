package net.sigmabeta.sage.ui.composables

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon as MaterialIcon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag as testTagModifier
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.testTag as testTagProperty
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import net.sigmabeta.sage.components.RowGlyph
import net.sigmabeta.sage.components.StatusTone
import net.sigmabeta.sage.components.ValueIcon
import net.sigmabeta.sage.ui.composables.subs.TintedIcon
import net.sigmabeta.sage.ui.composables.subs.TintedText
import net.sigmabeta.sage.ui.theme.sageStatusColors
import net.sigmabeta.sage.ui.vector

/** Test tags distinguishing which leading-glyph branch rendered; they carry no accessibility data. */
internal const val ROW_GLYPH_REGISTRY_TAG = "RowGlyph.registryGlyph"
internal const val ROW_GLYPH_APP_TAG = "RowGlyph.appGlyph"
internal const val ROW_GLYPH_INITIAL_TAG = "RowGlyph.initialGlyph"

/**
 * The 24 dp leading glyph shared by rows that take a [RowGlyph]: a tinted registry or app vector, or
 * an initial in a rounded square. The glyph is always decorative.
 */
@Composable
internal fun LeadingGlyph(
    glyph: RowGlyph,
    color: State<Color>,
    active: Boolean,
    modifier: Modifier = Modifier,
) {
    when (glyph) {
        is RowGlyph.Registry -> TintedIcon(
            imageVector = glyph.icon.vector(),
            contentDescription = null,
            tint = color,
            modifier = modifier.testTagModifier(ROW_GLYPH_REGISTRY_TAG),
        )

        is RowGlyph.App -> {
            val appGlyph = LocalSageRenderers.current.appGlyphFor(glyph.key)
            if (appGlyph != null) {
                TintedIcon(
                    imageVector = appGlyph,
                    contentDescription = null,
                    tint = color,
                    modifier = modifier.testTagModifier(ROW_GLYPH_APP_TAG),
                )
            } else {
                InitialGlyph(text = glyph.key, active = active, modifier = modifier)
            }
        }

        is RowGlyph.Initial -> InitialGlyph(text = glyph.text, active = active, modifier = modifier)
    }
}

@Composable
internal fun InitialGlyph(
    text: String,
    active: Boolean,
    modifier: Modifier = Modifier,
) {
    val containerColor = animateColorAsState(
        targetValue = if (active) {
            MaterialTheme.colorScheme.primaryContainer
        } else {
            MaterialTheme.colorScheme.surfaceContainerHighest
        },
        label = "InitialGlyph.containerColor",
    )
    val letterColor = animateColorAsState(
        targetValue = if (active) {
            MaterialTheme.colorScheme.onPrimaryContainer
        } else {
            MaterialTheme.colorScheme.onSurfaceVariant
        },
        label = "InitialGlyph.letterColor",
    )

    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .size(24.dp)
            .clip(RoundedCornerShape(6.dp))
            .drawBehind {
                drawRoundRect(
                    color = containerColor.value,
                    cornerRadius = CornerRadius(6.dp.toPx()),
                )
            }
            .clearAndSetSemantics {
                testTagProperty = ROW_GLYPH_INITIAL_TAG
            },
    ) {
        TintedText(
            text = text.firstOrNull()?.uppercaseChar()?.toString().orEmpty(),
            style = MaterialTheme.typography.labelLarge,
            color = letterColor,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            textAlign = TextAlign.Center,
        )
    }
}

/**
 * The 24 dp status icon of a [ValueIcon], tinted by its [StatusTone]. [contentDescription] defaults
 * to the icon's own description; a caller drops it when the same word already sits beside it.
 */
@Composable
internal fun ValueIconView(
    valueIcon: ValueIcon,
    modifier: Modifier = Modifier,
    contentDescription: String? = valueIcon.contentDescription,
) {
    MaterialIcon(
        imageVector = valueIcon.icon.vector(),
        contentDescription = contentDescription,
        tint = statusToneColor(valueIcon.tone),
        modifier = modifier.size(24.dp),
    )
}

@Composable
internal fun statusToneColor(tone: StatusTone): Color {
    val statusColors = sageStatusColors()
    return when (tone) {
        StatusTone.NEUTRAL -> MaterialTheme.colorScheme.onSurfaceVariant
        StatusTone.POSITIVE -> statusColors.positive
        StatusTone.CAUTION -> statusColors.caution
        StatusTone.NEGATIVE -> statusColors.negative
        StatusTone.MUTED -> statusColors.muted
    }
}
