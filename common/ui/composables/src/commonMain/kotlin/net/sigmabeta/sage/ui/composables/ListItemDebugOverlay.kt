package net.sigmabeta.sage.ui.composables

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp

/** The built-in list-item renderers, in the stable order the overlay colours are assigned in. */
internal val LIST_ITEM_DEBUG_OVERLAY_NAMES: List<String> = listOf(
    "ActionItem",
    "ButtonListItem",
    "CodeBlockListItem",
    "CollapsibleDetailsListItem",
    "ConfirmationListItem",
    "DraggableListItem",
    "EditTextListItem",
    "EmptyListIndicator",
    "ExpandingDropdownListItem",
    "FormMessageListItem",
    "GridImage",
    "HeroImage",
    "HorizontalScroller",
    "IconNameCaptionListItem",
    "IconNameListItem",
    "IconNameValueListItem",
    "ImageNameCaptionListItem",
    "ImageNameListItem",
    "LabelCheckboxItem",
    "LabelNoThingyItem",
    "LabelRatingListItem",
    "LabelValueListItem",
    "LevelBarListItem",
    "LoadingCtaItem",
    "LoadingItem",
    "LoadingLabelValueItem",
    "LoadingSectionHeader",
    "LoadingTextItem",
    "NameCaptionCheckboxListItem",
    "NameCaptionListItem",
    "NameCaptionValueActionListItem",
    "NameCaptionValueListItem",
    "NotifListItem",
    "SearchHistoryListItem",
    "SectionHeader",
    "SectionListItem",
    "SliderListItem",
    "SmallText",
    "StatusCard",
    "StepperListItem",
    "Subsection",
    "SubsectionHeader",
    "SummaryLine",
    "TextFieldListItem",
    "WideItem",
)

private const val DEBUG_OVERLAY_FILL_ALPHA = 0.25f
private val DEBUG_OVERLAY_BORDER_WIDTH = 2.dp
private const val DEBUG_OVERLAY_SATURATION = 0.75f
private const val DEBUG_OVERLAY_VALUE = 0.85f
private const val FULL_CIRCLE_DEGREES = 360f
private const val FALLBACK_HUE_MODULUS = 360

/**
 * The deterministic opaque overlay colour for a built-in list-item composable [name]: an evenly
 * spaced hue across the colour wheel unique to each built-in name, with a stable hashCode-derived
 * hue for unknown names.
 */
internal fun listItemDebugOverlayColor(name: String): Color {
    val index = LIST_ITEM_DEBUG_OVERLAY_NAMES.indexOf(name)
    val hue = if (index >= 0) {
        index * FULL_CIRCLE_DEGREES / LIST_ITEM_DEBUG_OVERLAY_NAMES.size
    } else {
        fallbackOverlayHue(name)
    }
    return Color.hsv(
        hue = hue,
        saturation = DEBUG_OVERLAY_SATURATION,
        value = DEBUG_OVERLAY_VALUE,
    )
}

private fun fallbackOverlayHue(name: String): Float =
    (((name.hashCode() % FALLBACK_HUE_MODULUS) + FALLBACK_HUE_MODULUS) % FALLBACK_HUE_MODULUS).toFloat()

/** Marks a modifier chain that already draws the overlay. It has no effect of its own. */
private object ListItemDebugOverlayMarker : Modifier.Element

/**
 * Paints the list-item debug overlay over this layout's full bounds when
 * [SageRenderers.showListItemDebugOverlay] is on: a translucent tint, a solid border just inside
 * the bounds, and [listItemName] in small grey text at the bottom centre. Returns `this` unchanged
 * when the switch is off, so layout, semantics and pixels stay identical to the default.
 *
 * Also returns `this` unchanged when the chain already draws an overlay: an app renderer may pass
 * the modifier it was handed on to a built-in row, and the first name is the one to show.
 */
@Composable
internal fun Modifier.listItemDebugOverlay(listItemName: String): Modifier {
    val enabled = LocalSageRenderers.current.showListItemDebugOverlay
    if (!enabled || any { it === ListItemDebugOverlayMarker }) return this

    val overlayColor = listItemDebugOverlayColor(listItemName)
    val textStyle = MaterialTheme.typography.labelSmall.copy(color = Color.Gray)
    val textMeasurer = rememberTextMeasurer()
    val textLayout = remember(listItemName, textStyle, textMeasurer) {
        textMeasurer.measure(
            text = listItemName,
            style = textStyle,
            maxLines = 1,
        )
    }
    val strokePx = with(LocalDensity.current) { DEBUG_OVERLAY_BORDER_WIDTH.toPx() }

    return this.then(ListItemDebugOverlayMarker).drawWithContent {
        drawContent()
        val width = size.width
        val height = size.height
        drawRect(
            color = overlayColor.copy(alpha = DEBUG_OVERLAY_FILL_ALPHA),
            size = size,
        )
        val inset = strokePx / 2f
        if (width > strokePx && height > strokePx) {
            drawRect(
                color = overlayColor,
                topLeft = Offset(inset, inset),
                size = Size(width - strokePx, height - strokePx),
                style = Stroke(width = strokePx),
            )
        }
        val textX = ((width - textLayout.size.width) / 2f).coerceAtLeast(0f)
        val textY = (height - textLayout.size.height).coerceAtLeast(0f)
        clipRect {
            drawText(
                textLayoutResult = textLayout,
                color = Color.Gray,
                topLeft = Offset(textX, textY),
            )
        }
    }
}
