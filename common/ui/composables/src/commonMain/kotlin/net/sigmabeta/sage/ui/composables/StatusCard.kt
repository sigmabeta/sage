package net.sigmabeta.sage.ui.composables

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import net.sigmabeta.sage.appcomm.ActionSink
import net.sigmabeta.sage.appcomm.SageAction
import net.sigmabeta.sage.components.StatusCardListModel

/**
 * Renderer for a [StatusCardListModel]: a sideways-row card with a leading glyph, a two-line name
 * over a one-line caption, and an optional toned status icon.
 *
 * The card sets its own width from the font scale (240 to 320 dp) unless its cell constrains it,
 * and its height from the measured name and caption line heights so every card in a row is the
 * same height. The whole card is one accessibility node and one click target that sends
 * `clickAction`; with [SageAction.Noop] it has no ripple, focus or click semantics. The glyph is
 * decorative, and the status description is dropped when it repeats the caption.
 */
@Composable
@Suppress("LongMethod")
fun StatusCard(
    model: StatusCardListModel,
    actionSink: ActionSink,
    modifier: Modifier,
    padding: PaddingValues,
) {
    val style = LocalSageRenderers.current.style
    val fontScale = LocalDensity.current.fontScale
    val cardWidth = (CARD_MIN_WIDTH * fontScale).coerceIn(CARD_MIN_WIDTH, CARD_MAX_WIDTH)
    val baseNameStyle = MaterialTheme.typography.titleSmall
    val baseCaptionStyle = MaterialTheme.typography.bodySmall
    val nameStyle = baseNameStyle.copy(lineHeightStyle = StatusCardLineHeightStyle)
    val captionStyle = baseCaptionStyle.copy(lineHeightStyle = StatusCardLineHeightStyle)
    val nameLineHeight = rememberMeasuredLineHeight(nameStyle)
    val captionLineHeight = rememberMeasuredLineHeight(captionStyle)
    val cardHeight = CARD_VERTICAL_PADDING + nameLineHeight + nameLineHeight + captionLineHeight
    val shape = RoundedCornerShape(style.wideItemCornerRadius)
    val glyphColor = rememberUpdatedState(MaterialTheme.colorScheme.onSurface)

    val clickAction = model.clickAction
    val cardSemantics = if (clickAction is SageAction.Noop) {
        Modifier.semantics(mergeDescendants = true) { }
    } else {
        Modifier.clickable(role = Role.Button) { actionSink.sendAction(clickAction) }
    }

    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier
            .listItemDebugOverlay("StatusCard")
            .padding(padding)
            .padding(vertical = style.itemVerticalSpacing)
            .width(cardWidth)
            .height(cardHeight)
            .shadow(elevation = style.cardElevation, shape = shape)
            .clip(shape)
            .background(MaterialTheme.colorScheme.surfaceContainer)
            .then(cardSemantics)
            .padding(horizontal = CARD_HORIZONTAL_PADDING, vertical = CARD_VERTICAL_HALF_PADDING),
    ) {
        LeadingGlyph(
            glyph = model.leading,
            color = glyphColor,
            active = false,
            modifier = Modifier.align(Alignment.CenterVertically),
        )

        Spacer(modifier = Modifier.width(GLYPH_TEXT_GAP))

        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = model.name,
                style = nameStyle,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (model.caption.isNotEmpty()) {
                Text(
                    text = model.caption,
                    style = captionStyle,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }

        model.statusIcon?.let { statusIcon ->
            Spacer(modifier = Modifier.width(STATUS_ICON_GAP))
            val description = if (model.caption == statusIcon.contentDescription) {
                null
            } else {
                statusIcon.contentDescription
            }
            ValueIconView(
                valueIcon = statusIcon,
                modifier = Modifier.align(Alignment.CenterVertically),
                contentDescription = description,
            )
        }
    }
}

internal val StatusCardLineHeightStyle = LineHeightStyle(
    alignment = LineHeightStyle.Alignment.Center,
    trim = LineHeightStyle.Trim.None,
)

private val CARD_MIN_WIDTH = 240.dp
private val CARD_MAX_WIDTH = 320.dp
private val CARD_HORIZONTAL_PADDING = 12.dp
private val CARD_VERTICAL_HALF_PADDING = 8.dp
private val CARD_VERTICAL_PADDING = CARD_VERTICAL_HALF_PADDING + CARD_VERTICAL_HALF_PADDING
private val GLYPH_TEXT_GAP = 12.dp
private val STATUS_ICON_GAP = 8.dp
