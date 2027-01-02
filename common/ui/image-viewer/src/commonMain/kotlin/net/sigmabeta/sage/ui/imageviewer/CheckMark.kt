package net.sigmabeta.sage.ui.imageviewer

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** The test tag of the tick in the chosen flip part and the chosen menu option. */
internal const val IMAGE_COMPARE_TICK_TAG = "sage.imageCompare.tick"

/** Material's check mark, drawn without an icon dependency; decorative, so hidden from screen readers. */
@Composable
internal fun CheckMark(color: Color, size: Dp = 18.dp, modifier: Modifier = Modifier) {
    Canvas(
        modifier
            .size(size)
            .testTag(IMAGE_COMPARE_TICK_TAG)
            .semantics { hideFromAccessibility() },
    ) {
        val unit = this.size.width / CHECK_UNIT
        val path = Path().apply {
            moveTo(X_START * unit, Y_START * unit)
            lineTo(X_LEFT * unit, Y_LEFT * unit)
            lineTo(X_LEFT_START * unit, Y_LEFT_START * unit)
            lineTo(X_START * unit, Y_BOTTOM * unit)
            lineTo(X_END * unit, Y_TOP * unit)
            lineTo(X_END_TOP * unit, Y_TOP_START * unit)
            close()
        }
        drawPath(path, color)
    }
}

private const val CHECK_UNIT = 24f
private const val X_LEFT_START = 3.41f
private const val X_LEFT = 4.83f
private const val X_START = 9f
private const val X_END_TOP = 19.59f
private const val X_END = 21f
private const val Y_TOP_START = 5.59f
private const val Y_TOP = 7f
private const val Y_LEFT = 12f
private const val Y_LEFT_START = 13.41f
private const val Y_START = 16.17f
private const val Y_BOTTOM = 19f
