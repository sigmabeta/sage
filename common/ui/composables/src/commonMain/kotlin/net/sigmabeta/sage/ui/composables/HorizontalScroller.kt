package net.sigmabeta.sage.ui.composables

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.absoluteOffset
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import net.sigmabeta.sage.appcomm.ActionSink
import net.sigmabeta.sage.components.HorizontalScrollerListModel

/**
 * A row of cards that scrolls sideways, with arrow buttons for a mouse. It stays at its start while new items arrive
 * there, and keeps its place once scrolled, as long as the first item in view is still in [model].
 *
 * @param listState For a caller that wants to know where the row is, or to move it.
 */
@Composable
@Suppress("MagicNumber", "LongMethod")
fun HorizontalScroller(
    model: HorizontalScrollerListModel,
    actionSink: ActionSink,
    showDebug: Boolean,
    modifier: Modifier,
    padding: PaddingValues,
    listState: LazyListState = rememberLazyListState(),
) {
    val items = model.scrollingItems
    val keys = remember(items) { items.map { it.dataId } }
    val prependState = remember(listState) { listState.asPrependState() }
    KeepStartOnPrepend(prependState, keys)

    val animationScale = LocalAnimationScale.current
    val layoutDirection = LocalLayoutDirection.current
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val scrollJob = remember { ScrollJob() }

    var rowSize by remember { mutableStateOf(IntSize.Zero) }
    val geometry = remember(rowSize, layoutDirection, density) {
        RowArrowGeometry(rowSize, layoutDirection, density)
    }
    val mouse = remember { RowArrowMouse() }
    val mouseOverRow = mouse.overRow
    val hoveredDirection by remember(mouse, geometry) { derivedStateOf { mouse.buttonIn(geometry) } }

    val canScrollBackward by remember(listState) { derivedStateOf { listState.canScrollBackward } }
    val canScrollForward by remember(listState) { derivedStateOf { listState.canScrollForward } }

    val previousSide = rememberRowArrowSide(
        enabled = mouseOverRow && canScrollBackward,
        hovered = hoveredDirection == RowArrowDirection.Previous,
        mouseOverRow = mouseOverRow,
        animationScale = animationScale,
        label = "rowArrowPrevious",
    )
    val nextSide = rememberRowArrowSide(
        enabled = mouseOverRow && canScrollForward,
        hovered = hoveredDirection == RowArrowDirection.Next,
        mouseOverRow = mouseOverRow,
        animationScale = animationScale,
        label = "rowArrowNext",
    )

    val clearInsetPx = with(density) { ROW_ARROW_CLEAR_INSET.toPx() }
    val scrollSpec = remember(animationScale) {
        spring<Float>(
            dampingRatio = Spring.DampingRatioNoBouncy,
            stiffness = scaledStiffness(Spring.StiffnessMediumLow, animationScale),
        )
    }
    val step: (RowArrowDirection) -> Unit = { direction ->
        scrollJob.job?.cancel()
        scrollJob.job = scope.launch {
            val layoutInfo = listState.layoutInfo
            val width = layoutInfo.viewportSize.width.toFloat()
            if (width > 0f) {
                // Item offsets start after the leading content padding; the width includes it.
                val cards = layoutInfo.visibleItemsInfo.map { item ->
                    val start = item.offset - layoutInfo.viewportStartOffset
                    RowArrowCard(start.toFloat(), (start + item.size).toFloat())
                }
                val delta = rowArrowDistance(direction, width, clearInsetPx, cards)
                if (delta != 0f) {
                    listState.animateScrollBy(delta, scrollSpec)
                }
            }
        }
    }

    val currentGeometry by rememberUpdatedState(geometry)
    val currentPreviousSide by rememberUpdatedState(previousSide)
    val currentNextSide by rememberUpdatedState(nextSide)
    val currentStep by rememberUpdatedState(step)

    val startOffset = if (layoutDirection == LayoutDirection.Ltr) {
        ROW_ARROW_INSET - ROW_ARROW_SHADOW_BOUNDS
    } else {
        ROW_ARROW_SHADOW_BOUNDS - ROW_ARROW_INSET
    }
    val endOffset = if (layoutDirection == LayoutDirection.Ltr) {
        ROW_ARROW_SHADOW_BOUNDS - ROW_ARROW_INSET
    } else {
        ROW_ARROW_INSET - ROW_ARROW_SHADOW_BOUNDS
    }

    Box(
        modifier = modifier
            .listItemDebugOverlay("HorizontalScroller")
            .fillMaxWidth()
            .wrapContentHeight()
            .onSizeChanged { rowSize = it }
            .rowArrowPointer(
                mouse = mouse,
                geometry = { currentGeometry },
                target = { if (it == RowArrowDirection.Previous) currentPreviousSide else currentNextSide },
                onClick = { currentStep(it) },
            ),
    ) {
        LazyRow(
            state = listState,
            contentPadding = padding,
            horizontalArrangement = Arrangement.spacedBy(ROW_ARROW_GAP),
            modifier = Modifier.watchPresses().fillMaxWidth().wrapContentHeight(),
        ) {
            items(
                items = items,
                key = { it.dataId },
                contentType = { it::class.simpleName },
            ) {
                it.Content(
                    sink = actionSink,
                    debug = showDebug,
                    mod = animatedRowModifier(listState, it.dataId),
                    pad = PaddingValues(),
                )
            }
        }

        if (previousSide.shown || nextSide.shown) {
            Box(Modifier.matchParentSize()) {
                if (previousSide.shown) {
                    RowArrowButton(
                        direction = RowArrowDirection.Previous,
                        enabled = previousSide.enabled,
                        hovered = hoveredDirection == RowArrowDirection.Previous,
                        interactionSource = previousSide.interactionSource,
                        alpha = previousSide.alpha,
                        size = geometry.buttonSize,
                        modifier = Modifier
                            .align(Alignment.CenterStart)
                            .absoluteOffset(x = startOffset),
                    )
                }
                if (nextSide.shown) {
                    RowArrowButton(
                        direction = RowArrowDirection.Next,
                        enabled = nextSide.enabled,
                        hovered = hoveredDirection == RowArrowDirection.Next,
                        interactionSource = nextSide.interactionSource,
                        alpha = nextSide.alpha,
                        size = geometry.buttonSize,
                        modifier = Modifier
                            .align(Alignment.CenterEnd)
                            .absoluteOffset(x = endOffset),
                    )
                }
            }
        }
    }
}

private class ScrollJob {
    var job: Job? = null
}

private class ArrowHold {
    var holding: Boolean = false
    var wasEnabled: Boolean = false
}

private class RowArrowSide(
    override val enabled: Boolean,
    override val takesClicks: Boolean,
    override val interactionSource: MutableInteractionSource,
    val shown: Boolean,
    val alpha: () -> Float,
) : RowArrowTarget

@Composable
private fun rememberRowArrowSide(
    enabled: Boolean,
    hovered: Boolean,
    mouseOverRow: Boolean,
    animationScale: Float,
    label: String,
): RowArrowSide {
    val hold = remember { ArrowHold() }
    val interactionSource = remember { MutableInteractionSource() }
    val held = !enabled && hovered && mouseOverRow && (hold.holding || hold.wasEnabled)
    val target = enabled || held
    SideEffect {
        if (enabled) {
            hold.holding = false
            hold.wasEnabled = true
        } else {
            hold.holding = held
            hold.wasEnabled = false
        }
    }
    val alphaState = animateFloatAsState(
        targetValue = if (target) 1f else 0f,
        animationSpec = tween(
            durationMillis = scaledMillis(
                if (target) BASE_FADE_IN_MILLIS else BASE_FADE_OUT_MILLIS,
                animationScale,
            ),
        ),
        label = label,
    )
    val keep = remember { mutableStateOf(false) }
    LaunchedEffect(target, alphaState) {
        if (target) {
            keep.value = true
        } else if (keep.value) {
            snapshotFlow { alphaState.value }.first { it == 0f }
            keep.value = false
        }
    }
    return RowArrowSide(
        enabled = enabled,
        takesClicks = target,
        interactionSource = interactionSource,
        shown = target || keep.value,
        alpha = { alphaState.value },
    )
}
