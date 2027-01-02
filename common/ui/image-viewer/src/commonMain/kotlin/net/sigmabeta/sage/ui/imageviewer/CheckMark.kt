package net.sigmabeta.sage.ui.imageviewer

import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import net.sigmabeta.sage.ui.Icon as SageIcon
import net.sigmabeta.sage.ui.vector

/** The test tag of the tick in the chosen flip part and the chosen menu option. */
internal const val IMAGE_COMPARE_TICK_TAG = "sage.imageCompare.tick"

/** SAGE's check icon, tinted and hidden from screen readers because the control speaks for it. */
@Composable
internal fun CheckMark(color: Color, size: Dp = 18.dp, modifier: Modifier = Modifier) {
    Icon(
        imageVector = SageIcon.Check.vector(),
        contentDescription = null,
        tint = color,
        modifier = modifier
            .size(size)
            .testTag(IMAGE_COMPARE_TICK_TAG)
            .semantics { hideFromAccessibility() },
    )
}
