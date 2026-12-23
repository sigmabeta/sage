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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.Layout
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
import kotlin.math.roundToInt
import net.sigmabeta.sage.appcomm.ActionSink
import net.sigmabeta.sage.components.Level
import net.sigmabeta.sage.components.LevelBarListModel
import net.sigmabeta.sage.ui.composables.subs.labeledRowPadding
import net.sigmabeta.sage.ui.composables.utils.FocusAreaShape
import net.sigmabeta.sage.ui.composables.utils.focusAreaOutset

internal const val LEVEL_BAR_BAR_TAG = "LevelBarListItem.bar"
internal const val LEVEL_BAR_START_LABEL_TAG = "LevelBarListItem.startLabel"
internal const val LEVEL_BAR_END_LABEL_TAG = "LevelBarListItem.endLabel"
internal const val LEVEL_BAR_LEGEND_ITEM_TAG_PREFIX = "LevelBarListItem.legend."

private val TITLE_BOTTOM_SPACING = 8.dp
private val TITLE_TO_BAR_SPACING = TITLE_BOTTOM_SPACING - LEVEL_BAR_VERTICAL_OVERHANG
private val NO_TITLE_TO_BAR_SPACING = ROW_TEXT_VERTICAL_PADDING - LEVEL_BAR_VERTICAL_OVERHANG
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
    val colors = LevelBarColors(
        levels = levelColors,
        empty = MaterialTheme.colorScheme.surfaceContainerHighest,
        border = MaterialTheme.colorScheme.outline,
        divider = MaterialTheme.colorScheme.onBackground,
    )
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
                .height(LEVEL_BAR_CANVAS_HEIGHT)
                .graphicsLayer(compositingStrategy = CompositingStrategy.Offscreen),
        ) {
            drawLevelBar(motion.frame(), colors, rtl)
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
            endInset = LEVEL_BAR_DIVIDER_MIN_INSET.toPx(),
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
                .focusAreaOutset(start = LEGEND_OUTSET, end = LEGEND_OUTSET)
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
