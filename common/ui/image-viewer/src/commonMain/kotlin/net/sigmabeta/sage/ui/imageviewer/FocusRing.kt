package net.sigmabeta.sage.ui.imageviewer

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** The width of a focused control's ring. */
internal val FOCUS_RING_WIDTH = 3.dp

/** How far a focused control's ring sits inside its bounds. */
internal val FOCUS_RING_INSET = 4.dp

/** Draws a focus ring inside the control when its node has the keyboard focus, unless it [isHidden]. */
@Composable
internal fun Modifier.focusRing(
    color: Color,
    corner: Dp,
    insetX: Dp = FOCUS_RING_INSET,
    insetY: Dp = FOCUS_RING_INSET,
    isHidden: Boolean = false,
): Modifier {
    var isFocused by remember { mutableStateOf(false) }
    return onFocusChanged { isFocused = it.isFocused }
        .drawWithContent {
            drawContent()
            if (isFocused && !isHidden) {
                val left = insetX.toPx()
                val top = insetY.toPx()
                val width = size.width - left * 2f
                val height = size.height - top * 2f
                if (width > 0f && height > 0f) {
                    drawRoundRect(
                        color = color,
                        topLeft = Offset(left, top),
                        size = Size(width, height),
                        cornerRadius = CornerRadius(corner.toPx()),
                        style = Stroke(FOCUS_RING_WIDTH.toPx()),
                    )
                }
            }
        }
}
