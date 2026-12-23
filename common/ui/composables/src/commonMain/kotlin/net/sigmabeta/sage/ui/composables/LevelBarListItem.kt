@file:Suppress("MagicNumber")

package net.sigmabeta.sage.ui.composables

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.offset
import net.sigmabeta.sage.appcomm.ActionSink
import net.sigmabeta.sage.components.Level
import net.sigmabeta.sage.components.LevelBarListModel
import net.sigmabeta.sage.ui.composables.subs.labeledRowPadding
import net.sigmabeta.sage.ui.composables.utils.FocusAreaShape

internal const val LEVEL_BAR_BAR_TAG = "LevelBarListItem.bar"
internal const val LEVEL_BAR_START_LABEL_TAG = "LevelBarListItem.startLabel"
internal const val LEVEL_BAR_END_LABEL_TAG = "LevelBarListItem.endLabel"

private val BAR_HEIGHT = 16.dp
private val BAR_VERTICAL_OVERHANG = 4.dp
private val BAR_CANVAS_HEIGHT = BAR_HEIGHT + BAR_VERTICAL_OVERHANG * 2
private val BAR_CORNER_RADIUS = 4.dp
private val LEVEL_END_CORNER_RADIUS = 4.dp
private val LEVEL_GAP = 2.dp
private val BAR_BORDER_WIDTH = 1.dp
private val TITLE_BOTTOM_SPACING = 8.dp
private val TITLE_TO_BAR_SPACING = TITLE_BOTTOM_SPACING - BAR_VERTICAL_OVERHANG
private val NO_TITLE_TO_BAR_SPACING = ROW_TEXT_VERTICAL_PADDING - BAR_VERTICAL_OVERHANG
private val LABELS_HORIZONTAL_GAP = 16.dp
private val LEGEND_OUTSET = 8.dp
private val LEGEND_ITEM_HORIZONTAL_PADDING = 8.dp
private val LEGEND_ITEM_VERTICAL_PADDING = 4.dp
private val SWATCH_SIZE = 12.dp
private val SWATCH_CORNER_RADIUS = 4.dp
private val SWATCH_LABEL_SPACING = 8.dp
private val LABEL_VALUE_SPACING = 4.dp

/**
 * The renderer for a [LevelBarListModel]: an optional title, a bar with the visible Levels against
 * a shared start and end, start and end labels, and a read-only legend. The row itself is not
 * clickable.
 */
@Composable
@Suppress("UNUSED_PARAMETER")
fun LevelBarListItem(
    model: LevelBarListModel,
    actionSink: ActionSink,
    modifier: Modifier,
    padding: PaddingValues,
) {
    val geometry = levelBarGeometry(
        visibleLevels = model.levels.mapIndexed { index, level ->
            LevelBarGeometryInput(position = index, value = level.value)
        },
        start = model.start,
        end = model.end,
    )
    val levelColors = listOf(
        MaterialTheme.colorScheme.primary,
        MaterialTheme.colorScheme.secondary,
        MaterialTheme.colorScheme.tertiary,
    )
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val barDescription = listOfNotNull(
        model.barDescription,
        model.startLabel,
        model.endLabel,
    ).joinToString(", ")

    Column(
        modifier = modifier
            .listItemDebugOverlay("LevelBarListItem")
            .labeledRowPadding(padding),
    ) {
        LevelBarTitle(
            title = model.title,
            color = MaterialTheme.colorScheme.onBackground,
        )
        LevelBarGraphic(
            geometry = geometry,
            levelColors = levelColors,
            startLabel = model.startLabel,
            endLabel = model.endLabel,
            barDescription = barDescription,
            rtl = rtl,
        )
        LevelBarLegend(
            levels = model.levels,
            levelColors = levelColors,
            textColor = MaterialTheme.colorScheme.onBackground,
            valueColor = MaterialTheme.colorScheme.onTertiaryContainer,
        )
    }
}

@Composable
private fun LevelBarTitle(title: String?, color: Color) {
    if (title != null) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            color = color,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = ROW_TEXT_VERTICAL_PADDING),
        )
        Spacer(modifier = Modifier.height(TITLE_TO_BAR_SPACING))
    } else {
        Spacer(modifier = Modifier.height(NO_TITLE_TO_BAR_SPACING))
    }
}

@Composable
private fun LevelBarGraphic(
    geometry: LevelBarGeometry,
    levelColors: List<Color>,
    startLabel: String,
    endLabel: String,
    barDescription: String,
    rtl: Boolean,
) {
    val emptyColor = MaterialTheme.colorScheme.surfaceContainerHighest
    val borderColor = MaterialTheme.colorScheme.outline
    val labelsColor = MaterialTheme.colorScheme.onSurfaceVariant
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .testTag(LEVEL_BAR_BAR_TAG)
            .semantics { contentDescription = barDescription },
    ) {
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(BAR_CANVAS_HEIGHT)
                .graphicsLayer(compositingStrategy = CompositingStrategy.Offscreen),
        ) {
            drawLevelBar(
                geometry = geometry,
                levelColors = levelColors,
                emptyColor = emptyColor,
                borderColor = borderColor,
                rtl = rtl,
            )
        }
        LevelBarLabels(
            startLabel = startLabel,
            endLabel = endLabel,
            color = labelsColor,
        )
    }
}

@Composable
private fun LevelBarLabels(
    startLabel: String,
    endLabel: String,
    color: Color,
) {
    BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
        val maxLabelWidth = ((maxWidth - LABELS_HORIZONTAL_GAP) / 2).coerceAtLeast(0.dp)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Box(modifier = Modifier.testTag(LEVEL_BAR_START_LABEL_TAG)) {
                LevelBarLabelText(
                    text = startLabel,
                    color = color,
                    maxWidth = maxLabelWidth,
                )
            }
            Box(modifier = Modifier.testTag(LEVEL_BAR_END_LABEL_TAG)) {
                LevelBarLabelText(
                    text = endLabel,
                    color = color,
                    maxWidth = maxLabelWidth,
                )
            }
        }
    }
}

@Composable
private fun LevelBarLabelText(
    text: String,
    color: Color,
    maxWidth: Dp,
) {
    Text(
        text = text,
        style = MaterialTheme.typography.bodySmall,
        color = color,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier
            .widthIn(max = maxWidth)
            .clearAndSetSemantics { },
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LevelBarLegend(
    levels: List<Level>,
    levelColors: List<Color>,
    textColor: Color,
    valueColor: Color,
) {
    BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
        val maxValueWidth = maxWidth * ROW_VALUE_MAX_WIDTH_FRACTION
        FlowRow(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalOutset(LEGEND_OUTSET),
        ) {
            levels.forEachIndexed { index, level ->
                LevelBarLegendItem(
                    label = level.label,
                    value = level.valueText,
                    swatchColor = levelColors[index],
                    maxValueWidth = maxValueWidth,
                    textColor = textColor,
                    valueColor = valueColor,
                )
            }
        }
    }
}

@Composable
private fun LevelBarLegendItem(
    label: String,
    value: String,
    swatchColor: Color,
    maxValueWidth: Dp,
    textColor: Color,
    valueColor: Color,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .heightIn(min = MIN_TOUCH_TARGET)
            .widthIn(min = MIN_TOUCH_TARGET)
            .clip(FocusAreaShape)
            .padding(
                horizontal = LEGEND_ITEM_HORIZONTAL_PADDING,
                vertical = LEGEND_ITEM_VERTICAL_PADDING,
            ),
    ) {
        Box(
            modifier = Modifier
                .size(SWATCH_SIZE)
                .background(swatchColor, RoundedCornerShape(SWATCH_CORNER_RADIUS)),
        )
        Spacer(modifier = Modifier.width(SWATCH_LABEL_SPACING))
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = textColor,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f, fill = false),
        )
        Spacer(modifier = Modifier.width(LABEL_VALUE_SPACING))
        Text(
            text = value,
            style = MaterialTheme.typography.labelMedium,
            color = valueColor,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.widthIn(max = maxValueWidth),
        )
    }
}

/** Lays this child out 8 dp wider on each side than the width it reports to its parent. */
private fun Modifier.horizontalOutset(outset: Dp): Modifier = layout { measurable, constraints ->
    val outsetPx = outset.roundToPx()
    val extra = outsetPx * 2
    val placeable = measurable.measure(constraints.offset(horizontal = extra))
    layout((placeable.width - extra).coerceAtLeast(0), placeable.height) {
        placeable.place(-outsetPx, 0)
    }
}

private fun DrawScope.drawLevelBar(
    geometry: LevelBarGeometry,
    levelColors: List<Color>,
    emptyColor: Color,
    borderColor: Color,
    rtl: Boolean,
) {
    val barWidth = size.width
    val barTop = BAR_VERTICAL_OVERHANG.toPx()
    val barHeight = BAR_HEIGHT.toPx()
    if (barWidth <= 0f || barHeight <= 0f) return
    val barRadius = BAR_CORNER_RADIUS.toPx()
    val barPath = Path().apply {
        addRoundRect(
            RoundRect(
                rect = Rect(0f, barTop, barWidth, barTop + barHeight),
                cornerRadius = CornerRadius(barRadius, barRadius),
            ),
        )
    }

    clipPath(barPath) {
        drawRoundRect(
            color = emptyColor,
            topLeft = Offset(0f, barTop),
            size = Size(barWidth, barHeight),
            cornerRadius = CornerRadius(barRadius, barRadius),
        )
        val borderWidth = BAR_BORDER_WIDTH.toPx()
        val inset = borderWidth / 2f
        val innerRadius = (barRadius - inset).coerceAtLeast(0f)
        drawRoundRect(
            color = borderColor,
            topLeft = Offset(inset, barTop + inset),
            size = Size(barWidth - borderWidth, barHeight - borderWidth),
            cornerRadius = CornerRadius(innerRadius, innerRadius),
            style = Stroke(width = borderWidth),
        )
        drawLevels(geometry, levelColors, rtl, barWidth, barTop, barHeight, barRadius)
    }
}

private fun DrawScope.drawLevels(
    geometry: LevelBarGeometry,
    levelColors: List<Color>,
    rtl: Boolean,
    barWidth: Float,
    barTop: Float,
    barHeight: Float,
    barRadius: Float,
) {
    val gap = LEVEL_GAP.toPx()
    val maxEndRadius = LEVEL_END_CORNER_RADIUS.toPx()
    geometry.levels.asReversed().forEach { level ->
        if (!level.draws) return@forEach
        val endWidth = kotlin.math.round(level.endFraction * barWidth.toDouble())
            .toFloat()
            .coerceIn(0f, barWidth)
        if (endWidth <= 0f) return@forEach
        val endRadius = minOf(maxEndRadius, endWidth / 2f)
        val clearPath = levelPath(
            rtl = rtl,
            barWidth = barWidth,
            width = endWidth + gap,
            barTop = barTop,
            barHeight = barHeight,
            startRadius = barRadius,
            endRadius = endRadius + gap,
        )
        drawPath(path = clearPath, color = Color.Black, blendMode = BlendMode.Clear)
        val shape = levelPath(
            rtl = rtl,
            barWidth = barWidth,
            width = endWidth,
            barTop = barTop,
            barHeight = barHeight,
            startRadius = barRadius,
            endRadius = endRadius,
        )
        drawPath(path = shape, color = levelColors[level.position])
    }
}

private fun levelPath(
    rtl: Boolean,
    barWidth: Float,
    width: Float,
    barTop: Float,
    barHeight: Float,
    startRadius: Float,
    endRadius: Float,
): Path {
    val left = if (rtl) barWidth - width else 0f
    val right = left + width
    val startCorner = CornerRadius(startRadius, startRadius)
    val endCorner = CornerRadius(endRadius, endRadius)
    val roundRect = if (rtl) {
        RoundRect(
            left = left,
            top = barTop,
            right = right,
            bottom = barTop + barHeight,
            topLeftCornerRadius = endCorner,
            topRightCornerRadius = startCorner,
            bottomRightCornerRadius = startCorner,
            bottomLeftCornerRadius = endCorner,
        )
    } else {
        RoundRect(
            left = left,
            top = barTop,
            right = right,
            bottom = barTop + barHeight,
            topLeftCornerRadius = startCorner,
            topRightCornerRadius = endCorner,
            bottomRightCornerRadius = endCorner,
            bottomLeftCornerRadius = startCorner,
        )
    }
    return Path().apply { addRoundRect(roundRect) }
}
