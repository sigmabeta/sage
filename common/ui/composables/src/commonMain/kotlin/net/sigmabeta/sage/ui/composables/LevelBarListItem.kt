@file:Suppress("MagicNumber")

package net.sigmabeta.sage.ui.composables

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.MutableInteractionSource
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
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.AbsoluteAlignment
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.offset
import kotlin.math.roundToInt
import net.sigmabeta.sage.appcomm.ActionSink
import net.sigmabeta.sage.components.Level
import net.sigmabeta.sage.components.LevelBarListModel
import net.sigmabeta.sage.ui.composables.subs.labeledRowPadding
import net.sigmabeta.sage.ui.composables.utils.FocusAreaShape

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
private val START_LABEL_RETURN_GAP = 8.dp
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
 *
 * The row first appears in its final state. Later changes to the values, visible Levels, scale and
 * texts animate at [LocalAnimationScale], without recomposing the row on every frame.
 */
@Composable
fun LevelBarListItem(
    model: LevelBarListModel,
    actionSink: ActionSink,
    modifier: Modifier,
    padding: PaddingValues,
) {
    // Another bar in the same place is a first appearance, not a change.
    key(model.levelBarId) {
        LevelBarContent(
            model = model,
            hiddenLevels = rememberHiddenLevelsState(model, actionSink),
            modifier = modifier
                .listItemDebugOverlay("LevelBarListItem")
                .labeledRowPadding(padding),
        )
    }
}

@Composable
private fun LevelBarContent(
    model: LevelBarListModel,
    hiddenLevels: HiddenLevelsState,
    modifier: Modifier,
) {
    val motion = rememberLevelBarMotion(
        levelIds = model.levels.map { it.id },
        targets = levelBarMotionTargets(
            levels = model.levels.map { level ->
                LevelBarMotionInput(value = level.value, visible = level.id !in hiddenLevels.hiddenLevelIds)
            },
            start = model.start,
            end = model.end,
        ),
    )
    val levelColors = listOf(
        MaterialTheme.colorScheme.primary,
        MaterialTheme.colorScheme.secondary,
        MaterialTheme.colorScheme.tertiary,
    )
    val barDescription = listOfNotNull(
        model.barDescription,
        model.startLabel,
        model.endLabel,
    ).joinToString(", ")

    Column(modifier = modifier) {
        LevelBarTitle(
            title = model.title,
            color = MaterialTheme.colorScheme.onBackground,
        )
        LevelBarGraphic(
            motion = motion,
            levelColors = levelColors,
            startLabel = model.startLabel,
            endLabel = model.endLabel,
            barDescription = barDescription,
        )
        LevelBarLegend(
            levels = model.levels,
            motions = motion.levels,
            levelColors = levelColors,
            hiddenLevelIds = hiddenLevels.hiddenLevelIds,
            onToggleLevel = hiddenLevels.onToggleLevel,
        )
    }
}

private class HiddenLevelsState(
    val hiddenLevelIds: Set<String>,
    val onToggleLevel: (String) -> Unit,
)

/**
 * The hidden Levels and what a tap on a legend item does. The row keeps its own hidden ids only
 * while it owns them: composing it as ViewModel-owned clears them, so it starts with every Level
 * shown when the ViewModel lets go. A row that is out of view for the whole time the ViewModel owns
 * the hidden Levels cannot notice, and comes back with the ids it had.
 */
@Composable
private fun rememberHiddenLevelsState(
    model: LevelBarListModel,
    actionSink: ActionSink,
): HiddenLevelsState {
    val viewModelOwned = model.hiddenLevelIds != null
    var rowHiddenIds by rememberSaveable(stateSaver = HiddenLevelIdsSaver) { mutableStateOf(emptySet()) }
    if (viewModelOwned) {
        // Nothing composed here reads the row's ids in this mode, so clearing them recomposes nothing.
        SideEffect { if (rowHiddenIds.isNotEmpty()) rowHiddenIds = emptySet() }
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
        CrossfadeText(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            color = color,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            contentAlignment = startAlignment(),
            animationScale = LocalAnimationScale.current,
            textModifier = Modifier.fillMaxWidth(),
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = ROW_TEXT_VERTICAL_PADDING),
        )
        Spacer(modifier = Modifier.height(TITLE_TO_BAR_SPACING))
    } else {
        Spacer(modifier = Modifier.height(NO_TITLE_TO_BAR_SPACING))
    }
}

/**
 * The start edge for [CrossfadeText], whose container aligns its texts as if the layout direction
 * were always left to right.
 */
@Composable
private fun startAlignment(): Alignment =
    if (LocalLayoutDirection.current == LayoutDirection.Rtl) AbsoluteAlignment.TopRight else AbsoluteAlignment.TopLeft

@Composable
private fun LevelBarGraphic(
    motion: LevelBarMotion,
    levelColors: List<Color>,
    startLabel: String,
    endLabel: String,
    barDescription: String,
) {
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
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
                frame = motion.frame(),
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
            motion = motion,
        )
    }
}

@Composable
private fun LevelBarLabels(
    startLabel: String,
    endLabel: String,
    color: Color,
    motion: LevelBarMotion,
) {
    val startLabelMotion = rememberLevelBarStartLabelMotion(motion)
    Layout(
        content = {
            Box(modifier = Modifier.testTag(LEVEL_BAR_START_LABEL_TAG)) {
                LevelBarLabelText(text = startLabel, color = color, contentAlignment = startAlignment())
            }
            Box(modifier = Modifier.testTag(LEVEL_BAR_END_LABEL_TAG)) {
                LevelBarLabelText(text = endLabel, color = color, contentAlignment = Alignment.TopCenter)
            }
        },
        modifier = Modifier.fillMaxWidth(),
    ) { measurables, constraints ->
        val horizontalGap = LABELS_HORIZONTAL_GAP.roundToPx()
        val maxLabelWidth = ((constraints.maxWidth - horizontalGap) / 2).coerceAtLeast(0)
        val labelConstraints = constraints.copy(minWidth = 0, maxWidth = maxLabelWidth)
        val startPlaceable = measurables[0].measure(labelConstraints)
        val endPlaceable = measurables[1].measure(labelConstraints)
        val sizes = LevelBarLabelSizes(
            barWidth = constraints.maxWidth.toFloat(),
            startLabelWidth = startPlaceable.width.toFloat(),
            endLabelWidth = endPlaceable.width.toFloat(),
            hideBelow = horizontalGap.toFloat(),
            showFrom = (horizontalGap + START_LABEL_RETURN_GAP.roundToPx()).toFloat(),
            endInset = DIVIDER_MIN_INSET.toPx(),
        )
        startLabelMotion.onMeasured(sizes, motion.targets.geometry)
        layout(constraints.maxWidth, maxOf(startPlaceable.height, endPlaceable.height)) {
            // The animated values are read here, so motion only places the labels again.
            val placement = sizes.placement(motion.endFraction, motion.extended)
            endPlaceable.placeRelative(placement.endLabelStart.roundToInt(), 0)
            val opacity = startLabelMotion.opacity(placement, sizes.hideBelow)
            if (opacity >= 1f) {
                startPlaceable.placeRelative(0, 0)
            } else if (opacity > 0f) {
                startPlaceable.placeRelativeWithLayer(0, 0) { alpha = opacity }
            }
        }
    }
}

@Composable
private fun LevelBarLabelText(
    text: String,
    color: Color,
    contentAlignment: Alignment,
) {
    CrossfadeText(
        text = text,
        style = MaterialTheme.typography.bodySmall,
        color = color,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        contentAlignment = contentAlignment,
        animationScale = LocalAnimationScale.current,
        modifier = Modifier.clearAndSetSemantics { },
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LevelBarLegend(
    levels: List<Level>,
    motions: List<LevelBarLevelMotion>,
    levelColors: List<Color>,
    hiddenLevelIds: Set<String>,
    onToggleLevel: (String) -> Unit,
) {
    BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
        val maxValueWidth = maxWidth * ROW_VALUE_MAX_WIDTH_FRACTION
        FlowRow(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalOutset(LEGEND_OUTSET)
                .clipSides(),
        ) {
            levels.forEachIndexed { index, level ->
                key(level.id) {
                    LevelBarLegendItem(
                        level = level,
                        motion = motions[index],
                        swatchColor = levelColors[index],
                        shown = level.id !in hiddenLevelIds,
                        onToggle = { onToggleLevel(level.id) },
                        maxValueWidth = maxValueWidth,
                    )
                }
            }
        }
    }
}

@Composable
private fun LevelBarLegendItem(
    level: Level,
    motion: LevelBarLevelMotion,
    swatchColor: Color,
    shown: Boolean,
    onToggle: () -> Unit,
    maxValueWidth: Dp,
) {
    val interactionSource = remember { MutableInteractionSource() }
    Box(
        propagateMinConstraints = true,
        modifier = Modifier
            .heightIn(min = MIN_TOUCH_TARGET)
            .widthIn(min = MIN_TOUCH_TARGET)
            .testTag(LEVEL_BAR_LEGEND_ITEM_TAG_PREFIX + level.id)
            .toggleable(
                value = shown,
                interactionSource = interactionSource,
                indication = null,
                role = Role.Switch,
                onValueChange = { onToggle() },
            ),
    ) {
        LevelBarLegendTexts(level, motion, maxValueWidth)
        // Clips the swatch and the state layer over the whole item, but not the texts: one that
        // grows is wider than the item until the item's size has caught up with it.
        Box(
            contentAlignment = Alignment.CenterStart,
            modifier = Modifier
                .matchParentSize()
                .clip(FocusAreaShape)
                .indication(interactionSource, LocalIndication.current)
                .padding(horizontal = LEGEND_ITEM_HORIZONTAL_PADDING, vertical = LEGEND_ITEM_VERTICAL_PADDING),
        ) {
            LevelBarSwatch(swatchColor, motion)
        }
    }
}

/** The label and value of a legend item, after the space its swatch takes. */
@Composable
private fun LevelBarLegendTexts(
    level: Level,
    motion: LevelBarLevelMotion,
    maxValueWidth: Dp,
) {
    val hiddenTextColor = MaterialTheme.colorScheme.onSurfaceVariant
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.padding(
            horizontal = LEGEND_ITEM_HORIZONTAL_PADDING,
            vertical = LEGEND_ITEM_VERTICAL_PADDING,
        ),
    ) {
        Spacer(modifier = Modifier.width(SWATCH_SIZE + SWATCH_LABEL_SPACING))
        LevelBarLegendText(
            text = level.label,
            style = MaterialTheme.typography.bodySmall,
            color = ShownColor(motion, MaterialTheme.colorScheme.onBackground, hiddenTextColor),
            modifier = Modifier.weight(1f, fill = false),
        )
        Spacer(modifier = Modifier.width(LABEL_VALUE_SPACING))
        LevelBarLegendText(
            text = level.valueText,
            style = MaterialTheme.typography.labelMedium,
            color = ShownColor(motion, MaterialTheme.colorScheme.onTertiaryContainer, hiddenTextColor),
            modifier = Modifier.widthIn(max = maxValueWidth),
        )
    }
}

@Composable
private fun LevelBarLegendText(
    text: String,
    style: TextStyle,
    color: State<Color>,
    modifier: Modifier,
) {
    CrossfadeText(
        text = text,
        style = style,
        maxLines = 2,
        overflow = TextOverflow.Ellipsis,
        contentAlignment = startAlignment(),
        animationScale = LocalAnimationScale.current,
        clipToSize = false,
        animatedColor = color,
        modifier = modifier,
    )
}

/** A legend text's colour, between [hidden] and [shown] as its Level fades. Read while drawing. */
private data class ShownColor(
    private val motion: LevelBarLevelMotion,
    private val shown: Color,
    private val hidden: Color,
) : State<Color> {
    override val value: Color
        get() = when (val amount = motion.shownAmount) {
            0f -> hidden
            1f -> shown
            else -> lerp(hidden, shown, amount)
        }
}

/**
 * A swatch that is filled when its Level shows and hollow when it is hidden. In between, the fill
 * fades over the border.
 */
@Composable
private fun LevelBarSwatch(color: Color, motion: LevelBarLevelMotion) {
    val shape = RoundedCornerShape(SWATCH_CORNER_RADIUS)
    Box(modifier = Modifier.size(SWATCH_SIZE)) {
        Box(
            modifier = Modifier
                .matchParentSize()
                .graphicsLayer { alpha = if (motion.shownAmount < 1f) 1f else 0f }
                .border(BorderStroke(SWATCH_BORDER_WIDTH, color), shape),
        )
        Box(
            modifier = Modifier
                .matchParentSize()
                .graphicsLayer { alpha = motion.shownAmount }
                .background(color, shape),
        )
    }
}

/**
 * Cuts off what is drawn past the start and end edges, but not above or below. A legend text that
 * grows is drawn whole before its item has the size for it: in the last item of a line it would
 * leave the row until the item wraps, and one that grows to a second line may be taller than the
 * legend. Between items it may briefly run under the next item's swatch.
 */
private fun Modifier.clipSides(): Modifier = drawWithContent {
    // Skia ignores a clip with infinite edges, so this leaves the legend's own height free on each side.
    clipRect(top = -size.height, bottom = size.height * 2) { this@drawWithContent.drawContent() }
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
    frame: LevelBarFrame,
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
                frame = frame,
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
            frame = frame,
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
    frame: LevelBarFrame,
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
        endFraction = frame.endFraction,
        extended = true,
        minInset = DIVIDER_MIN_INSET.toPx(),
    )
    val dividerWidth = DIVIDER_WIDTH.toPx()

    clipPath(barPath(barWidth, barTop, barHeight, barRadius)) {
        drawBarTrack(emptyColor, borderColor, barWidth, barTop, barHeight, barRadius)
        drawLevels(frame, levelColors, emptyColor, barWidth, barTop, barHeight, barRadius)
        if (frame.divider > 0f) {
            drawDividerGap(endX, dividerWidth, barTop, barHeight, frame.divider)
        }
    }
    if (frame.divider > 0f) {
        drawDivider(dividerColor, endX, barTop, barHeight, dividerWidth, frame.divider)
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
    opacity: Float,
) {
    val gapHalf = dividerWidth / 2f + DIVIDER_GAP.toPx()
    drawRect(
        color = Color.Black,
        topLeft = Offset(endX - gapHalf, barTop),
        size = Size(gapHalf * 2f, barHeight),
        alpha = opacity,
        blendMode = clearing(opacity),
    )
}

private fun DrawScope.drawDivider(
    dividerColor: Color,
    endX: Float,
    barTop: Float,
    barHeight: Float,
    dividerWidth: Float,
    opacity: Float,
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
        alpha = opacity,
    )
}

private fun DrawScope.drawLevels(
    frame: LevelBarFrame,
    levelColors: List<Color>,
    emptyColor: Color,
    barWidth: Float,
    barTop: Float,
    barHeight: Float,
    barRadius: Float,
) {
    val gap = LEVEL_GAP.toPx()
    val maxEndRadius = LEVEL_END_CORNER_RADIUS.toPx()
    frame.levels.asReversed().forEach { level ->
        val endWidth = levelBarPixel(level.endFraction, barWidth)
        if (endWidth <= 0f) return@forEach
        val endRadius = minOf(maxEndRadius, endWidth / 2f)
        val clearPath = levelPath(
            width = endWidth + gap,
            barTop = barTop,
            barHeight = barHeight,
            startRadius = barRadius,
            endRadius = endRadius + gap,
        )
        drawPath(path = clearPath, color = Color.Black, alpha = level.shown, blendMode = clearing(level.shown))
        val shape = levelPath(
            width = endWidth,
            barTop = barTop,
            barHeight = barHeight,
            startRadius = barRadius,
            endRadius = endRadius,
        )
        withOpacity(level.shown) {
            clipPath(shape) {
                levelBarPartSpans(level, barWidth).forEach { span ->
                    drawLevelPart(span, levelColors[level.position], levelColors, emptyColor, barTop, barHeight)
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
    levelColors: List<Color>,
    emptyColor: Color,
    barTop: Float,
    barHeight: Float,
) {
    val part = span.part
    val topLeft = Offset(span.startX, barTop)
    val partSize = Size(span.endX - span.startX, barHeight)
    if (part.striped <= 0f) {
        drawRect(color = color, topLeft = topLeft, size = partSize)
        return
    }
    drawRect(color = emptyColor, topLeft = topLeft, size = partSize)
    part.tints.forEachIndexed { index, tint ->
        val tintColor = levelColors[tint.position].copy(alpha = TINT_ALPHA)
        // The first tint lies on the empty colour. A later one covers the tint below it, so it
        // brings its own empty colour along.
        val covering = if (index == 0) tintColor else tintColor.compositeOver(emptyColor)
        drawRect(color = covering, topLeft = topLeft, size = partSize, alpha = tint.amount)
    }
    if (part.striped < 1f) {
        drawRect(color = color, topLeft = topLeft, size = partSize, alpha = 1f - part.striped)
    }
    val forward = (1f + part.lean) / 2f
    if (forward > 0f) drawStripes(color, forward, sign = 1f, span, barTop, barHeight)
    if (forward < 1f) drawStripes(color, 1f - forward, sign = -1f, span, barTop, barHeight)
}

private fun DrawScope.drawStripes(
    color: Color,
    opacity: Float,
    sign: Float,
    span: LevelBarPartSpan,
    barTop: Float,
    barHeight: Float,
) {
    val startX = span.startX
    val endX = span.endX
    val phaseAtStart = span.phase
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
        drawPath(path = stripes, color = color, alpha = opacity)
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
