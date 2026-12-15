package net.sigmabeta.sage.ui.composables.utils

import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.isSpecified

/** The height of one line of text in [style], falling back to its font size when no line height is set. */
@Composable
internal fun TextStyle.lineBoxHeight(): Dp {
    val height = if (lineHeight.isSpecified) lineHeight else fontSize
    return with(LocalDensity.current) { height.toDp() }
}
