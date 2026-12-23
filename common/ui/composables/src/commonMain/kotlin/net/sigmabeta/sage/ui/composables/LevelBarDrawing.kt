package net.sigmabeta.sage.ui.composables

import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.unit.dp

private val BAR_HEIGHT = 16.dp

/** How far the divider reaches above and below the bar. */
internal val LEVEL_BAR_VERTICAL_OVERHANG = 4.dp

/** The height [drawLevelBar] draws in: the bar and the divider's overhang. */
internal val LEVEL_BAR_CANVAS_HEIGHT = BAR_HEIGHT + LEVEL_BAR_VERTICAL_OVERHANG * 2

/** How far inside each edge of the bar the divider's centre stays. */
internal val LEVEL_BAR_DIVIDER_MIN_INSET = 1.dp

private val BAR_CORNER_RADIUS = 4.dp
private val LEVEL_END_CORNER_RADIUS = 4.dp
private val LEVEL_GAP = 2.dp
private val BAR_BORDER_WIDTH = 1.dp
private val DIVIDER_WIDTH = 2.dp
private val DIVIDER_HEIGHT = 24.dp
private val DIVIDER_CORNER_RADIUS = 1.dp
private val DIVIDER_GAP = 2.dp
private val STRIPE_PERIOD = 8.dp
private const val TINT_ALPHA = 0.30f

/** What a Level Bar is drawn with. [levels] are in declared order. */
internal data class LevelBarColors(
    val levels: List<Color>,
    val empty: Color,
    val border: Color,
    val divider: Color,
)

/** Where the bar's body is in the canvas, in pixels. It starts at the canvas's start. */
private class BarMetrics(
    val width: Float,
    val top: Float,
    val height: Float,
    val radius: Float,
)

/** Draws [frame] from left to right, or mirrored when [rtl]. Needs an offscreen layer to clear gaps in. */
internal fun DrawScope.drawLevelBar(frame: LevelBarFrame, colors: LevelBarColors, rtl: Boolean) {
    val bar = BarMetrics(
        width = size.width,
        top = LEVEL_BAR_VERTICAL_OVERHANG.toPx(),
        height = BAR_HEIGHT.toPx(),
        radius = BAR_CORNER_RADIUS.toPx(),
    )
    if (bar.width <= 0f || bar.height <= 0f) return
    if (rtl) {
        scale(scaleX = -1f, scaleY = 1f, pivot = Offset(bar.width / 2f, 0f)) {
            drawLevelBarContent(frame, colors, bar)
        }
    } else {
        drawLevelBarContent(frame, colors, bar)
    }
}

private fun DrawScope.drawLevelBarContent(frame: LevelBarFrame, colors: LevelBarColors, bar: BarMetrics) {
    // Only the divider uses this. It keeps its inset while it fades out on a scale that is back at 1.
    val endX = levelBarEndX(
        barWidth = bar.width,
        endFraction = frame.endFraction,
        extended = true,
        minInset = LEVEL_BAR_DIVIDER_MIN_INSET.toPx(),
    )
    val dividerWidth = DIVIDER_WIDTH.toPx()

    clipPath(barPath(bar)) {
        drawBarTrack(colors, bar)
        drawLevels(frame, colors, bar)
        if (frame.divider > 0f) {
            drawDividerGap(endX, dividerWidth, bar, frame.divider)
        }
    }
    if (frame.divider > 0f) {
        drawDivider(colors.divider, endX, bar, dividerWidth, frame.divider)
    }
}

private fun barPath(bar: BarMetrics): Path = Path().apply {
    addRoundRect(
        RoundRect(
            rect = Rect(0f, bar.top, bar.width, bar.top + bar.height),
            cornerRadius = CornerRadius(bar.radius, bar.radius),
        ),
    )
}

private fun DrawScope.drawBarTrack(
    colors: LevelBarColors,
    bar: BarMetrics,
) {
    drawRoundRect(
        color = colors.empty,
        topLeft = Offset(0f, bar.top),
        size = Size(bar.width, bar.height),
        cornerRadius = CornerRadius(bar.radius, bar.radius),
    )
    val borderWidth = BAR_BORDER_WIDTH.toPx()
    val inset = borderWidth / 2f
    val innerRadius = (bar.radius - inset).coerceAtLeast(0f)
    drawRoundRect(
        color = colors.border,
        topLeft = Offset(inset, bar.top + inset),
        size = Size(bar.width - borderWidth, bar.height - borderWidth),
        cornerRadius = CornerRadius(innerRadius, innerRadius),
        style = Stroke(width = borderWidth),
    )
}

private fun DrawScope.drawDividerGap(
    endX: Float,
    dividerWidth: Float,
    bar: BarMetrics,
    opacity: Float,
) {
    val gapHalf = dividerWidth / 2f + DIVIDER_GAP.toPx()
    drawRect(
        color = Color.Black,
        topLeft = Offset(endX - gapHalf, bar.top),
        size = Size(gapHalf * 2f, bar.height),
        alpha = opacity,
        blendMode = clearing(opacity),
    )
}

private fun DrawScope.drawDivider(
    dividerColor: Color,
    endX: Float,
    bar: BarMetrics,
    dividerWidth: Float,
    opacity: Float,
) {
    val dividerHeight = DIVIDER_HEIGHT.toPx()
    val dividerRadius = DIVIDER_CORNER_RADIUS.toPx()
    drawRoundRect(
        color = dividerColor,
        topLeft = Offset(
            x = endX - dividerWidth / 2f,
            y = bar.top + (bar.height - dividerHeight) / 2f,
        ),
        size = Size(dividerWidth, dividerHeight),
        cornerRadius = CornerRadius(dividerRadius, dividerRadius),
        alpha = opacity,
    )
}

private fun DrawScope.drawLevels(
    frame: LevelBarFrame,
    colors: LevelBarColors,
    bar: BarMetrics,
) {
    val gap = LEVEL_GAP.toPx()
    val maxEndRadius = LEVEL_END_CORNER_RADIUS.toPx()
    frame.levels.asReversed().forEach { level ->
        val endWidth = levelBarPixel(level.endFraction, bar.width)
        if (endWidth <= 0f) return@forEach
        val endRadius = minOf(maxEndRadius, endWidth / 2f)
        // A path too narrow for its corners shrinks all of them, so a narrow Level leaves its start
        // corners to the bar's clip and keeps its end corners whole.
        val startRadius = if (endWidth < bar.radius + maxEndRadius) 0f else bar.radius
        val clearPath = levelPath(
            width = endWidth + gap,
            bar = bar,
            startRadius = startRadius,
            endRadius = endRadius + gap,
        )
        drawPath(path = clearPath, color = Color.Black, alpha = level.shown, blendMode = clearing(level.shown))
        val shape = levelPath(
            width = endWidth,
            bar = bar,
            startRadius = startRadius,
            endRadius = endRadius,
        )
        withOpacity(level.shown) {
            clipPath(shape) {
                levelBarPartSpans(level, bar.width).forEach { span ->
                    drawLevelPart(span, colors.levels[level.position], colors, bar)
                }
            }
        }
    }
}

/** Clears what is drawn below, wholly at full [opacity] and otherwise in proportion to it. */
private fun clearing(opacity: Float): BlendMode = if (opacity >= 1f) BlendMode.Clear else BlendMode.DstOut

/** Draws [block] as one picture at [opacity], so what overlaps inside it does not show through. */
private inline fun DrawScope.withOpacity(opacity: Float, block: DrawScope.() -> Unit) {
    if (opacity >= 1f) {
        block()
        return
    }
    val canvas = drawContext.canvas
    canvas.saveLayer(Rect(Offset.Zero, size), Paint().apply { alpha = opacity })
    block()
    canvas.restore()
}

/**
 * Draws one part of a Level: its [color], or stripes of it over the tinted empty colour. While the
 * stripes appear or disappear, [color] partly covers what is between them, and while they change
 * direction, both directions show partly.
 */
private fun DrawScope.drawLevelPart(
    span: LevelBarPartSpan,
    color: Color,
    colors: LevelBarColors,
    bar: BarMetrics,
) {
    val part = span.part
    val topLeft = Offset(span.startX, bar.top)
    val partSize = Size(span.endX - span.startX, bar.height)
    if (part.striped <= 0f) {
        drawRect(color = color, topLeft = topLeft, size = partSize)
        return
    }
    drawRect(color = colors.empty, topLeft = topLeft, size = partSize)
    part.tints.forEachIndexed { index, tint ->
        val tintColor = colors.levels[tint.position].copy(alpha = TINT_ALPHA)
        // The first tint lies on the empty colour. A later one covers the tint below it, so it
        // brings its own empty colour along.
        val covering = if (index == 0) tintColor else tintColor.compositeOver(colors.empty)
        drawRect(color = covering, topLeft = topLeft, size = partSize, alpha = tint.amount)
    }
    if (part.striped < 1f) {
        drawRect(color = color, topLeft = topLeft, size = partSize, alpha = 1f - part.striped)
    }
    val forward = (1f + part.lean) / 2f
    if (forward > 0f) drawStripes(color, forward, sign = 1f, span, bar)
    if (forward < 1f) drawStripes(color, 1f - forward, sign = -1f, span, bar)
}

private fun DrawScope.drawStripes(
    color: Color,
    opacity: Float,
    sign: Float,
    span: LevelBarPartSpan,
    bar: BarMetrics,
) {
    val startX = span.startX
    val endX = span.endX
    val phaseAtStart = span.phase
    val period = STRIPE_PERIOD.toPx()
    val halfPeriod = period / 2f
    val phaseAtEnd = phaseAtStart + sign * (endX - startX)
    val centerY = bar.top + bar.height / 2f
    val halfHeight = bar.height / 2f
    val minS = minOf(phaseAtStart, phaseAtEnd) - halfHeight
    val maxS = maxOf(phaseAtStart, phaseAtEnd) + halfHeight
    val firstK = kotlin.math.floor((minS / period).toDouble()).toInt() - 1
    val lastK = kotlin.math.ceil((maxS / period).toDouble()).toInt() + 1
    val stripes = Path()
    for (k in firstK..lastK) {
        val s0 = k * period
        val s1 = s0 + halfPeriod
        stripes.moveTo(startX, centerY + s0 - phaseAtStart)
        stripes.lineTo(endX, centerY + s0 - phaseAtEnd)
        stripes.lineTo(endX, centerY + s1 - phaseAtEnd)
        stripes.lineTo(startX, centerY + s1 - phaseAtStart)
        stripes.close()
    }
    clipRect(left = startX, top = bar.top, right = endX, bottom = bar.top + bar.height) {
        drawPath(path = stripes, color = color, alpha = opacity)
    }
}

private fun levelPath(
    width: Float,
    bar: BarMetrics,
    startRadius: Float,
    endRadius: Float,
): Path {
    val startCorner = CornerRadius(startRadius, startRadius)
    val endCorner = CornerRadius(endRadius, endRadius)
    val roundRect = RoundRect(
        left = 0f,
        top = bar.top,
        right = width,
        bottom = bar.top + bar.height,
        topLeftCornerRadius = startCorner,
        topRightCornerRadius = endCorner,
        bottomRightCornerRadius = endCorner,
        bottomLeftCornerRadius = startCorner,
    )
    return Path().apply { addRoundRect(roundRect) }
}
