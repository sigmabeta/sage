package net.sigmabeta.sage.ui.composables

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Row metrics shared by the renderers and their loading placeholders, so a placeholder keeps the
 * row's height and alignment.
 */
internal val ACTION_ICON_SIZE = 24.dp
internal val ACTION_ICON_VERTICAL_PADDING = 12.dp
internal val ACTION_ICON_LABEL_SPACING = 12.dp
internal val ROW_TEXT_VERTICAL_PADDING = 16.dp
internal val FORM_ROW_VERTICAL_PADDING = 8.dp
internal val LABELED_ROW_SPACING = 8.dp
internal val NAME_CAPTION_SPACING = 4.dp
internal val LOADING_PILL_HEIGHT = 14.dp

/** The width, inside its margins, at and above which a row that adapts to its own width uses its wide layout. */
internal val WIDE_ROW_MIN_WIDTH = 600.dp

/** At most this share of a row's width goes to its value, so the name and caption keep theirs. */
internal const val ROW_VALUE_MAX_WIDTH_FRACTION = 0.45f

/** The smallest a button or icon that takes clicks inside a row or bar may be, in each direction. */
internal val MIN_TOUCH_TARGET = 48.dp

/** The content padding of a button at the end of a row, tighter than Material's default. */
internal val TRAILING_BUTTON_CONTENT_PADDING = PaddingValues(
    horizontal = 12.dp,
    vertical = FORM_ROW_VERTICAL_PADDING,
)

/** The height of a real one-line run in [style], matching the text layout the rows draw. */
@Composable
internal fun rememberMeasuredLineHeight(style: TextStyle): Dp {
    val measurer = rememberTextMeasurer()
    return with(LocalDensity.current) {
        measurer.measure(text = " ", style = style, maxLines = 1).size.height.toDp()
    }
}
