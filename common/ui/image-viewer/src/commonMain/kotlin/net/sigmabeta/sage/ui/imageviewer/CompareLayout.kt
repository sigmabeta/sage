package net.sigmabeta.sage.ui.imageviewer

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import kotlin.math.floor

/** Where the controls are, and the least they take of the window's height or width. */
internal enum class CompareArrangement(val controls: Dp) {
    /** Below the image, in three lines. */
    NARROW(144.dp),

    /** Below the image, in two lines. */
    WIDE(92.dp),

    /** At the end side, where a low window has room to spare. */
    SIDE(360.dp),
}

internal fun arrangementFor(window: DpSize): CompareArrangement = when {
    window.height < 480.dp && window.width >= 600.dp -> CompareArrangement.SIDE
    window.width >= 840.dp -> CompareArrangement.WIDE
    else -> CompareArrangement.NARROW
}

/** One image on the stage: where it is drawn, in pixels, and which one it is. */
internal data class ComparePane(val side: CompareShow, val area: Rect)

/** Both images at once. Each has its name above its pane. */
internal data class BothPanes(val isSideBySide: Boolean, val before: Rect, val after: Rect)

/**
 * Lays both versions of an [image], in dp, out on a [stage], in pixels: side by side or one above the other,
 * whichever draws them larger. Each pane leaves room for a name [nameHeight] pixels high above it.
 */
internal fun bothPanes(image: Size, stage: Size, density: Float, nameHeight: Float): BothPanes {
    val name = floor(nameHeight)
    val line = lineWidth(density)
    val beside = Size(
        width = floor((stage.width - line) / 2f).coerceAtLeast(1f),
        height = (stage.height - name).coerceAtLeast(1f),
    )
    val stacked = Size(
        width = stage.width.coerceAtLeast(1f),
        height = (floor(stage.height / 2f) - name).coerceAtLeast(1f),
    )
    val isSideBySide = CompareView(image, beside, density).fit >= CompareView(image, stacked, density).fit
    val pane = if (isSideBySide) beside else stacked
    val second = if (isSideBySide) Offset(beside.width + line, name) else Offset(0f, name + pane.height + name)
    return BothPanes(isSideBySide, Rect(Offset(0f, name), pane), Rect(second, pane))
}

/** The line between two images side by side, in pixels. */
internal fun lineWidth(density: Float): Float = maxOf(1f, floor(density))
