package net.sigmabeta.sage.ui.imageviewer

import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** The three parts of the flip control: Before, After and Both in one rounded outline. */
@Composable
internal fun CompareFlipControl(
    state: ImageCompareState,
    text: ImageCompareText,
    modifier: Modifier = Modifier,
) {
    val names = listOf(
        CompareShow.BEFORE to text.before,
        CompareShow.AFTER to text.after,
        CompareShow.BOTH to text.both,
    )
    val style = MaterialTheme.typography.labelLarge
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val band = with(density) {
        val heights = names.map { (_, name) ->
            measurer.measure(AnnotatedString(name), style = style, maxLines = 1).size.height
        }
        maxOf(40.dp, heights.max().toDp() + 8.dp)
    }
    val touchHeight = maxOf(48.dp, band)
    BoxWithConstraints(modifier, contentAlignment = Alignment.Center) {
        val partWidthPx = with(density) { maxWidth.toPx() } / names.size.toFloat()
        val tickWidth = with(density) { (TICK_SIZE + TICK_GAP).toPx() }
        val showTick = names.all { (_, name) ->
            measurer.measure(AnnotatedString(name), style = style, maxLines = 1, softWrap = false)
                .size.width + tickWidth <= partWidthPx + HALF_PIXEL
        }
        FlipParts(state, names, showTick, band, Modifier.fillMaxWidth().height(touchHeight))
    }
}

private data class FlipPart(
    val show: CompareShow,
    val name: String,
    val index: Int,
    val isSelected: Boolean,
    val isEnabled: Boolean,
)

@Composable
private fun FlipParts(
    state: ImageCompareState,
    names: List<Pair<CompareShow, String>>,
    showTick: Boolean,
    band: Dp,
    modifier: Modifier,
) {
    val item = state.currentItem
    val shown = state.shown
    val outline = MaterialTheme.colorScheme.outline
    val parts = names.mapIndexed { index, (show, name) ->
        val exists = when (show) {
            CompareShow.BEFORE -> item?.before != null
            CompareShow.AFTER -> item?.after != null
            CompareShow.BOTH -> item?.isOfTwo == true
        }
        val enabled = item != null && exists
        FlipPart(show, name, index, isSelected = enabled && shown == show, isEnabled = enabled)
    }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier
            .selectableGroup()
            .drawWithContent {
                drawContent()
                val bandPx = band.toPx()
                val top = (size.height - bandPx) / 2f
                drawRoundRect(
                    color = outline,
                    topLeft = Offset(0f, top),
                    size = Size(size.width, bandPx),
                    cornerRadius = CornerRadius(CORNER.toPx()),
                    style = Stroke(1.dp.toPx()),
                )
            },
    ) {
        parts.forEach { part ->
            Box(Modifier.weight(1f).fillMaxHeight()) {
                CompareTooltip(controlTooltip(part.name, flipKey(part.show))) {
                    FlipPartButton(part, showTick, band, state::show, Modifier.fillMaxSize())
                }
            }
        }
    }
}

private fun flipKey(show: CompareShow): String = if (show == CompareShow.BOTH) "B" else "F"

@Composable
private fun FlipPartButton(
    part: FlipPart,
    showTick: Boolean,
    band: Dp,
    onSelect: (CompareShow) -> Unit,
    modifier: Modifier,
) {
    var isFocused by remember { mutableStateOf(false) }
    val colors = MaterialTheme.colorScheme
    val interaction = remember { MutableInteractionSource() }
    Box(
        modifier = modifier
            .onFocusChanged { isFocused = it.isFocused }
            .selectable(
                selected = part.isSelected,
                interactionSource = interaction,
                indication = null,
                enabled = part.isEnabled,
                role = Role.RadioButton,
                onClick = { onSelect(part.show) },
            )
            .drawBehind { drawFlipPart(part, isFocused, band.toPx(), colors) },
        contentAlignment = Alignment.Center,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(TICK_GAP),
        ) {
            if (showTick && part.isSelected) CheckMark(colors.onPrimary, size = TICK_SIZE)
            Text(
                text = part.name,
                style = MaterialTheme.typography.labelLarge,
                color = when {
                    !part.isEnabled -> colors.onSurface.copy(alpha = DISABLED_ALPHA)
                    part.isSelected -> colors.onPrimary
                    else -> colors.onSurface
                },
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

private fun DrawScope.drawFlipPart(part: FlipPart, isFocused: Boolean, bandPx: Float, colors: ColorScheme) {
    val top = (size.height - bandPx) / 2f
    val rect = Rect(0f, top, size.width, top + bandPx)
    val radius = CornerRadius(CORNER.toPx())
    val start = if (part.index == 0) radius else CornerRadius.Zero
    val end = if (part.index == 2) radius else CornerRadius.Zero
    if (part.isSelected) {
        val path = Path().apply {
            addRoundRect(
                RoundRect(
                    rect = rect,
                    topLeft = start,
                    bottomLeft = start,
                    topRight = end,
                    bottomRight = end,
                ),
            )
        }
        drawPath(path, colors.primary)
    }
    if (part.index > 0) {
        drawLine(
            color = colors.outline,
            start = Offset(0f, top),
            end = Offset(0f, top + bandPx),
            strokeWidth = 1.dp.toPx(),
        )
    }
    if (isFocused) {
        val inset = RING_INSET.toPx()
        drawRoundRect(
            color = colors.secondary,
            topLeft = Offset(inset, top + inset),
            size = Size(size.width - inset * 2f, bandPx - inset * 2f),
            cornerRadius = CornerRadius((CORNER - RING_INSET).toPx()),
            style = Stroke(RING_WIDTH.toPx()),
        )
    }
}

private val CORNER = 20.dp
private val TICK_SIZE = 18.dp
private val TICK_GAP = 6.dp
private val RING_INSET = 4.dp
private val RING_WIDTH = 3.dp
private const val DISABLED_ALPHA = 0.38f
private const val HALF_PIXEL = 0.5f
