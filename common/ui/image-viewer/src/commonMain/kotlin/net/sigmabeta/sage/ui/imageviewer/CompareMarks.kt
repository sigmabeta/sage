package net.sigmabeta.sage.ui.imageviewer

import androidx.compose.material3.ColorScheme
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.unit.DpRect
import androidx.compose.ui.unit.dp

/** This area of an image drawn from [topLeft], where each of its dp takes [pixelsPerDp] of the display. */
internal fun DpRect.placedAt(topLeft: Offset, pixelsPerDp: Float): Rect = Rect(
    left = topLeft.x + left.value * pixelsPerDp,
    top = topLeft.y + top.value * pixelsPerDp,
    right = topLeft.x + right.value * pixelsPerDp,
    bottom = topLeft.y + bottom.value * pixelsPerDp,
)

/** A hairline around an [image], outside it, so that it covers nothing and a white image ends somewhere. */
internal fun DrawScope.drawEdge(image: Rect, color: Color) {
    val width = EDGE.toPx()
    val edge = image.inflate(width / 2f)
    drawRect(color, edge.topLeft, edge.size, style = Stroke(width))
}

/**
 * Frames each of [areas] and dims the rest of the [image]. A frame is as wide at any scale, and stays outside what
 * changed. Its bright line lies between two dark ones, so that it can be seen on any image.
 */
internal fun DrawScope.drawHighlight(areas: List<Rect>, image: Rect, colors: ColorScheme) {
    val frames = areas.map { it.inflate(FRAME_GAP.toPx()) }
    if (frames.isEmpty()) return
    outside(frames) { drawRect(colors.scrim.copy(alpha = DIMMED), image.topLeft, image.size) }
    val corner = CornerRadius(FRAME_CORNER.toPx())
    frames.forEach { frame ->
        drawRoundRect(colors.scrim, frame.topLeft, frame.size, corner, Stroke((FRAME + FRAME_EDGE * 2).toPx()))
        drawRoundRect(colors.tertiaryFixed, frame.topLeft, frame.size, corner, Stroke(FRAME.toPx()))
    }
}

/** Runs [draw] with every one of [frames] cut out. */
private fun DrawScope.outside(frames: List<Rect>, draw: DrawScope.() -> Unit) {
    val frame = frames.firstOrNull()
    if (frame == null) {
        draw()
    } else {
        clipRect(frame.left, frame.top, frame.right, frame.bottom, ClipOp.Difference) {
            outside(frames.drop(1), draw)
        }
    }
}

private val EDGE = 1.dp

/** From what changed to the middle of its frame. */
private val FRAME_GAP = 4.dp
private val FRAME = 2.dp
private val FRAME_EDGE = 1.dp
private val FRAME_CORNER = 4.dp
private const val DIMMED = 0.4f
