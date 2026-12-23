@file:Suppress("MagicNumber")

package net.sigmabeta.sage.ui.composables

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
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
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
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
import kotlin.math.roundToInt

internal const val LEVEL_BAR_BAR_TAG = "LevelBarListItem.bar"
internal const val LEVEL_BAR_START_LABEL_TAG = "LevelBarListItem.startLabel"
internal const val LEVEL_BAR_END_LABEL_TAG = "LevelBarListItem.endLabel"
internal const val LEVEL_BAR_LEGEND_ITEM_TAG_PREFIX = "LevelBarListItem.legend."

private val BAR_HEIGHT = 16.dp
private val BAR_VERTICAL_OVERHANG = 4.dp
private val BAR_CANVAS_HEIGHT = BAR_HEIGHT + BAR_VERTICAL_OVERHANG * 2
private val BAR_CORNER_RADIUS = 4.dp
private val LEVEL_END_CORNER_RADIUS = 4.dp
private val LEVEL_GAP = 2.dp
private val BAR_BORDER_WIDTH = 1.dp
private val DIVIDER_WIDTH = 2.dp
private val DIVIDER_HEIGHT = 24.dp
private val DIVIDER_CORNER_RADIUS = 1.dp
private val DIVIDER_GAP = 2.dp
private val DIVIDER_MIN_INSET = 1.dp
private val STRIPE_PERIOD = 8.dp
private const val TINT_ALPHA = 0.30f
private val TITLE_BOTTOM_SPACING = 8.dp
private val TITLE_TO_BAR_SPACING = TITLE_BOTTOM_SPACING - BAR_VERTICAL_OVERHANG
private val NO_TITLE_TO_BAR_SPACING = ROW_TEXT_VERTICAL_PADDING - BAR_VERTICAL_OVERHANG
private val LABELS_HORIZONTAL_GAP = 16.dp
private val LEGEND_OUTSET = 8.dp
private val LEGEND_ITEM_HORIZONTAL_PADDING = 8.dp
private val LEGEND_ITEM_VERTICAL_PADDING = 4.dp
private val SWATCH_SIZE = 12.dp
private val SWATCH_CORNER_RADIUS = 4.dp
private val SWATCH_BORDER_WIDTH = 2.dp
private val SWATCH_LABEL_SPACING = 8.dp
private val LABEL_VALUE_SPACING = 4.dp

private val HiddenLevelIdsSaver = listSaver<Set<String>, String>(
    save = { it.toList() },
    restore = { it.toSet() },
)

/**
 * The renderer for a [LevelBarListModel]: an optional title, a bar with the visible Levels against
 * a shared start and end, start and end labels, and a legend whose items hide or show their Level.
 * The row itself is not clickable.
 */
@Composable
fun LevelBarListItem(
    model: LevelBarListModel,
    actionSink: ActionSink,
    modifier: Modifier,
    padding: PaddingValues,
) {
    val hiddenLevels = rememberHiddenLevelsState(model, actionSink)
    val geometry = levelBarGeometry(
        visibleLevels = model.levels.mapIndexedNotNull { index, level ->
            if (level.id in hiddenLevels.hiddenLevelIds) {
                null
            } else {
                LevelBarGeometryInput(position = index, value = level.value)
            }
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
            hiddenLevelIds = hiddenLevels.hiddenLevelIds,
            onToggleLevel = hiddenLevels.onToggleLevel,
            textColor = MaterialTheme.colorScheme.onBackground,
            valueColor = MaterialTheme.colorScheme.onTertiaryContainer,
        )
    }
}

private class HiddenLevelsState(
    val hiddenLevelIds: Set<String>,
    val onToggleLevel: (String) -> Unit,
)

@Composable
private fun rememberHiddenLevelsState(
    model: LevelBarListModel,
    actionSink: ActionSink,
): HiddenLevelsState {
    val viewModelOwned = model.hiddenLevelIds != null
    var rowHiddenIds by rememberSaveable(
        model.levelBarId,
        viewModelOwned,
        stateSaver = HiddenLevelIdsSaver,
    ) {
        mutableStateOf(emptySet())
    }
    val onToggleLevel: (String) -> Unit = { levelId ->
        if (viewModelOwned) {
            model.onToggleLevel?.let { buildAction ->
                actionSink.sendAction(buildAction(levelId))
            }
        } else {
            rowHiddenIds = if (levelId in rowHiddenIds) {
                rowHiddenIds - levelId
            } else {
                rowHiddenIds + levelId
            }
        }
    }
    return HiddenLevelsState(model.hiddenLevelIds ?: rowHiddenIds, onToggleLevel)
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
    val dividerColor = MaterialTheme.colorScheme.onBackground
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
                dividerColor = dividerColor,
                rtl = rtl,
            )
        }
        LevelBarLabels(
            startLabel = startLabel,
            endLabel = endLabel,
            color = labelsColor,
            endFraction = geometry.endFraction,
            extended = geometry.extended,
        )
    }
}

@Composable
private fun LevelBarLabels(
    startLabel: String,
    endLabel: String,
    color: Color,
    endFraction: Double,
    extended: Boolean,
) {
    Layout(
        content = {
            Box(modifier = Modifier.testTag(LEVEL_BAR_START_LABEL_TAG)) {
                LevelBarLabelText(text = startLabel, color = color)
            }
            Box(modifier = Modifier.testTag(LEVEL_BAR_END_LABEL_TAG)) {
                LevelBarLabelText(text = endLabel, color = color)
            }
        },
        modifier = Modifier.fillMaxWidth(),
    ) { measurables, constraints ->
        val barWidth = constraints.maxWidth.toFloat()
        val horizontalGap = LABELS_HORIZONTAL_GAP.roundToPx()
        val maxLabelWidth = ((constraints.maxWidth - horizontalGap) / 2).coerceAtLeast(0)
        val labelConstraints = constraints.copy(minWidth = 0, maxWidth = maxLabelWidth)
        val startPlaceable = measurables[0].measure(labelConstraints)
        val endPlaceable = measurables[1].measure(labelConstraints)
        val placement = levelBarLabelPlacement(
            barWidth = barWidth,
            endX = levelBarEndX(
                barWidth = barWidth,
                endFraction = endFraction,
                extended = extended,
                minInset = DIVIDER_MIN_INSET.toPx(),
            ),
            startLabelWidth = startPlaceable.width.toFloat(),
            endLabelWidth = endPlaceable.width.toFloat(),
            minGap = horizontalGap.toFloat(),
        )
        val rtl = layoutDirection == LayoutDirection.Rtl
        val height = maxOf(startPlaceable.height, endPlaceable.height)
        layout(constraints.maxWidth, height) {
            val endLabelStart = placement.endLabelStart.roundToInt()
            val endX = if (rtl) {
                constraints.maxWidth - endLabelStart - endPlaceable.width
            } else {
                endLabelStart
            }
            endPlaceable.place(endX, 0)
            if (placement.startLabelVisible) {
                val startX = if (rtl) {
                    constraints.maxWidth - startPlaceable.width
                } else {
                    0
                }
                startPlaceable.place(startX, 0)
            }
        }
    }
}

@Composable
private fun LevelBarLabelText(
    text: String,
    color: Color,
) {
    Text(
        text = text,
        style = MaterialTheme.typography.bodySmall,
        color = color,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier.clearAndSetSemantics { },
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LevelBarLegend(
    levels: List<Level>,
    levelColors: List<Color>,
    hiddenLevelIds: Set<String>,
    onToggleLevel: (String) -> Unit,
    textColor: Color,
    valueColor: Color,
) {
    val hiddenTextColor = MaterialTheme.colorScheme.onSurfaceVariant
    BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
        val maxValueWidth = maxWidth * ROW_VALUE_MAX_WIDTH_FRACTION
        FlowRow(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalOutset(LEGEND_OUTSET),
        ) {
            levels.forEachIndexed { index, level ->
                val shown = level.id !in hiddenLevelIds
                LevelBarLegendItem(
                    levelId = level.id,
                    label = level.label,
                    value = level.valueText,
                    swatchColor = levelColors[index],
                    shown = shown,
                    onToggle = { onToggleLevel(level.id) },
                    maxValueWidth = maxValueWidth,
                    textColor = if (shown) textColor else hiddenTextColor,
                    valueColor = if (shown) valueColor else hiddenTextColor,
                )
            }
        }
    }
}

@Composable
private fun LevelBarLegendItem(
    levelId: String,
    label: String,
    value: String,
    swatchColor: Color,
    shown: Boolean,
    onToggle: () -> Unit,
    maxValueWidth: Dp,
    textColor: Color,
    valueColor: Color,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .heightIn(min = MIN_TOUCH_TARGET)
            .widthIn(min = MIN_TOUCH_TARGET)
            .testTag(LEVEL_BAR_LEGEND_ITEM_TAG_PREFIX + levelId)
            .clip(FocusAreaShape)
            .toggleable(
                value = shown,
                role = Role.Switch,
                onValueChange = { onToggle() },
            )
            .padding(
                horizontal = LEGEND_ITEM_HORIZONTAL_PADDING,
                vertical = LEGEND_ITEM_VERTICAL_PADDING,
            ),
    ) {
        LevelBarSwatch(color = swatchColor, shown = shown)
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

@Composable
private fun LevelBarSwatch(color: Color, shown: Boolean) {
    val shape = RoundedCornerShape(SWATCH_CORNER_RADIUS)
    val appearance = if (shown) {
        Modifier.background(color, shape)
    } else {
        Modifier.border(BorderStroke(SWATCH_BORDER_WIDTH, color), shape)
    }
    Box(modifier = Modifier.size(SWATCH_SIZE).then(appearance))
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
    dividerColor: Color,
    rtl: Boolean,
) {
    val barWidth = size.width
    val barHeight = BAR_HEIGHT.toPx()
    if (barWidth <= 0f || barHeight <= 0f) return
    if (rtl) {
        scale(scaleX = -1f, scaleY = 1f, pivot = Offset(barWidth / 2f, 0f)) {
            drawLevelBarContent(
                geometry = geometry,
                levelColors = levelColors,
                emptyColor = emptyColor,
                borderColor = borderColor,
                dividerColor = dividerColor,
                barWidth = barWidth,
                barHeight = barHeight,
            )
        }
    } else {
        drawLevelBarContent(
            geometry = geometry,
            levelColors = levelColors,
            emptyColor = emptyColor,
            borderColor = borderColor,
            dividerColor = dividerColor,
            barWidth = barWidth,
            barHeight = barHeight,
        )
    }
}

private fun DrawScope.drawLevelBarContent(
    geometry: LevelBarGeometry,
    levelColors: List<Color>,
    emptyColor: Color,
    borderColor: Color,
    dividerColor: Color,
    barWidth: Float,
    barHeight: Float,
) {
    val barTop = BAR_VERTICAL_OVERHANG.toPx()
    val barRadius = BAR_CORNER_RADIUS.toPx()
    val endX = levelBarEndX(
        barWidth = barWidth,
        endFraction = geometry.endFraction,
        extended = geometry.extended,
        minInset = DIVIDER_MIN_INSET.toPx(),
    )
    val dividerWidth = DIVIDER_WIDTH.toPx()

    clipPath(barPath(barWidth, barTop, barHeight, barRadius)) {
        drawBarTrack(emptyColor, borderColor, barWidth, barTop, barHeight, barRadius)
        drawLevels(geometry, levelColors, emptyColor, barWidth, barTop, barHeight, barRadius)
        if (geometry.extended) {
            drawDividerGap(endX, dividerWidth, barTop, barHeight)
        }
    }
    if (geometry.extended) {
        drawDivider(dividerColor, endX, barTop, barHeight, dividerWidth)
    }
}

private fun barPath(
    barWidth: Float,
    barTop: Float,
    barHeight: Float,
    barRadius: Float,
): Path = Path().apply {
    addRoundRect(
        RoundRect(
            rect = Rect(0f, barTop, barWidth, barTop + barHeight),
            cornerRadius = CornerRadius(barRadius, barRadius),
        ),
    )
}

private fun DrawScope.drawBarTrack(
    emptyColor: Color,
    borderColor: Color,
    barWidth: Float,
    barTop: Float,
    barHeight: Float,
    barRadius: Float,
) {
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
}

private fun DrawScope.drawDividerGap(
    endX: Float,
    dividerWidth: Float,
    barTop: Float,
    barHeight: Float,
) {
    val gapHalf = dividerWidth / 2f + DIVIDER_GAP.toPx()
    drawRect(
        color = Color.Black,
        topLeft = Offset(endX - gapHalf, barTop),
        size = Size(gapHalf * 2f, barHeight),
        blendMode = BlendMode.Clear,
    )
}

private fun DrawScope.drawDivider(
    dividerColor: Color,
    endX: Float,
    barTop: Float,
    barHeight: Float,
    dividerWidth: Float,
) {
    val dividerHeight = DIVIDER_HEIGHT.toPx()
    val dividerRadius = DIVIDER_CORNER_RADIUS.toPx()
    drawRoundRect(
        color = dividerColor,
        topLeft = Offset(
            x = endX - dividerWidth / 2f,
            y = barTop + (barHeight - dividerHeight) / 2f,
        ),
        size = Size(dividerWidth, dividerHeight),
        cornerRadius = CornerRadius(dividerRadius, dividerRadius),
    )
}

private fun DrawScope.drawLevels(
    geometry: LevelBarGeometry,
    levelColors: List<Color>,
    emptyColor: Color,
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
            width = endWidth + gap,
            barTop = barTop,
            barHeight = barHeight,
            startRadius = barRadius,
            endRadius = endRadius + gap,
        )
        drawPath(path = clearPath, color = Color.Black, blendMode = BlendMode.Clear)
        val shape = levelPath(
            width = endWidth,
            barTop = barTop,
            barHeight = barHeight,
            startRadius = barRadius,
            endRadius = endRadius,
        )
        clipPath(shape) {
            drawLevelParts(
                level = level,
                levelColors = levelColors,
                emptyColor = emptyColor,
                barWidth = barWidth,
                barTop = barTop,
                barHeight = barHeight,
                endWidth = endWidth,
            )
        }
    }
}

private fun DrawScope.drawLevelParts(
    level: LevelBarLevelGeometry,
    levelColors: List<Color>,
    emptyColor: Color,
    barWidth: Float,
    barTop: Float,
    barHeight: Float,
    endWidth: Float,
) {
    val color = levelColors[level.position]
    var phaseAtEnd: Float? = null
    level.parts.forEachIndexed { index, part ->
        val startPx = kotlin.math.round(part.startFraction * barWidth.toDouble())
            .toFloat()
            .coerceIn(0f, barWidth)
        val endPx = if (index == level.parts.lastIndex) {
            endWidth
        } else {
            kotlin.math.round(part.endFraction * barWidth.toDouble())
                .toFloat()
                .coerceIn(0f, barWidth)
        }
        if (endPx <= startPx) return@forEachIndexed
        val direction = part.stripeDirection
        if (direction == null) {
            drawRect(
                color = color,
                topLeft = Offset(startPx, barTop),
                size = Size(endPx - startPx, barHeight),
            )
            phaseAtEnd = endPx
        } else {
            drawRect(
                color = emptyColor,
                topLeft = Offset(startPx, barTop),
                size = Size(endPx - startPx, barHeight),
            )
            part.tintPosition?.let { tintPosition ->
                drawRect(
                    color = levelColors[tintPosition].copy(alpha = TINT_ALPHA),
                    topLeft = Offset(startPx, barTop),
                    size = Size(endPx - startPx, barHeight),
                )
            }
            val phaseAtStart = phaseAtEnd ?: startPx
            val sign = if (direction == LevelBarStripeDirection.Forward) 1f else -1f
            drawStripes(
                color = color,
                sign = sign,
                startX = startPx,
                endX = endPx,
                phaseAtStart = phaseAtStart,
                barTop = barTop,
                barHeight = barHeight,
            )
            phaseAtEnd = phaseAtStart + sign * (endPx - startPx)
        }
    }
}

private fun DrawScope.drawStripes(
    color: Color,
    sign: Float,
    startX: Float,
    endX: Float,
    phaseAtStart: Float,
    barTop: Float,
    barHeight: Float,
) {
    val period = STRIPE_PERIOD.toPx()
    val halfPeriod = period / 2f
    val phaseAtEnd = phaseAtStart + sign * (endX - startX)
    val centerY = barTop + barHeight / 2f
    val halfHeight = barHeight / 2f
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
    clipRect(left = startX, top = barTop, right = endX, bottom = barTop + barHeight) {
        drawPath(path = stripes, color = color)
    }
}

private fun levelPath(
    width: Float,
    barTop: Float,
    barHeight: Float,
    startRadius: Float,
    endRadius: Float,
): Path {
    val startCorner = CornerRadius(startRadius, startRadius)
    val endCorner = CornerRadius(endRadius, endRadius)
    val roundRect = RoundRect(
        left = 0f,
        top = barTop,
        right = width,
        bottom = barTop + barHeight,
        topLeftCornerRadius = startCorner,
        topRightCornerRadius = endCorner,
        bottomRightCornerRadius = endCorner,
        bottomLeftCornerRadius = startCorner,
    )
    return Path().apply { addRoundRect(roundRect) }
}
