package net.sigmabeta.sage.ui.composables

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
internal val LOADING_PILL_HEIGHT = 14.dp

/** The height of a real one-line run in [style], matching the text layout the rows draw. */
@Composable
internal fun rememberMeasuredLineHeight(style: TextStyle): Dp {
    val measurer = rememberTextMeasurer()
    return with(LocalDensity.current) {
        measurer.measure(text = " ", style = style, maxLines = 1).size.height.toDp()
    }
}
