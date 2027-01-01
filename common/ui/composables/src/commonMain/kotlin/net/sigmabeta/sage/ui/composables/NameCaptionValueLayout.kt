package net.sigmabeta.sage.ui.composables

import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

private val MAIN_TO_TRAILING_SPACING = 8.dp

/**
 * The layout of the name/caption/value row: a name above a caption in the width the trailing
 * content leaves free, both sides vertically centred.
 *
 * The row draws its own text. Its vertical metrics differ from a plain `Text`, and a row with an
 * active state paints its text in the draw phase, which is not pixel-identical.
 *
 * [trailing] receives the widest its value may be, measured before [contentPadding] is taken off.
 */
@Composable
internal fun NameCaptionValueLayout(
    name: @Composable () -> Unit,
    caption: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(),
    trailing: @Composable (maxValueWidth: Dp) -> Unit,
) {
    BoxWithConstraints(modifier = modifier) {
        val maxValueWidth = maxWidth * ROW_VALUE_MAX_WIDTH_FRACTION
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .wrapContentHeight()
                .padding(contentPadding),
        ) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .wrapContentHeight(),
            ) {
                name()
                Spacer(modifier = Modifier.height(NAME_CAPTION_SPACING))
                caption()
            }
            Spacer(modifier = Modifier.width(MAIN_TO_TRAILING_SPACING))
            trailing(maxValueWidth)
        }
    }
}
