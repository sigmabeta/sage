package net.sigmabeta.sage.ui.composables

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.absoluteOffset
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.wrapContentHeight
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
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.pointerInput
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

@Composable
@Suppress("MagicNumber", "LongMethod")
fun HorizontalScroller(
    model: HorizontalScrollerListModel,
    actionSink: ActionSink,
    showDebug: Boolean,
    modifier: Modifier,
    padding: PaddingValues,
) {
    val items = model.scrollingItems
    val keys = remember(items) { items.map { it.dataId } }
    val listState = rememberLazyListState()
    val prependState = remember(listState) { listState.asPrependState() }
    KeepStartOnPrepend(prependState, keys)

    val animationScale = LocalAnimationScale.current
    val layoutDirection = LocalLayoutDirection.current
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val scrollJob = remember { ScrollJob() }

    var rowSize by remember { mutableStateOf(IntSize.Zero) }
    val mouseOverState = remember { mutableStateOf(false) }
    val pointerPosition = remember { mutableStateOf<Offset?>(null) }
    val mouseOverRow = mouseOverState.value

    val canScrollBackward by remember(listState) { derivedStateOf { listState.canScrollBackward } }
    val canScrollForward by remember(listState) { derivedStateOf { listState.canScrollForward } }

    val rowHeightDp = if (rowSize.height > 0) {
        with(density) { rowSize.height.toDp() }
    } else {
        ROW_ARROW_SIZE
    }
    val buttonSize = minOf(ROW_ARROW_SIZE, rowHeightDp)

    val hoveredDirection by remember(rowSize, density, layoutDirection, buttonSize) {
        derivedStateOf {
            val pos = pointerPosition.value
            val rowHasSize = rowSize.width > 0 && rowSize.height > 0
            if (!mouseOverState.value || pos == null || !rowHasSize) {
                null
            } else {
                val size = with(density) { buttonSize.toPx() }
                val inset = with(density) { ROW_ARROW_INSET.toPx() }
                val top = (rowSize.height - size) / 2f
                val bottom = top + size
                if (pos.y < top || pos.y > bottom) {
                    null
                } else {
                    val startOnRight = layoutDirection == LayoutDirection.Rtl
                    val startLeft = if (startOnRight) rowSize.width - inset - size else inset
                    val endLeft = if (startOnRight) inset else rowSize.width - inset - size
                    when {
                        pos.x in startLeft..(startLeft + size) -> RowArrowDirection.Previous
                        pos.x in endLeft..(endLeft + size) -> RowArrowDirection.Next
                        else -> null
                    }
                }
            }
        }
    }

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
            .pointerInput(Unit) {
                awaitPointerEventScope {
                    while (true) {
                        val event = awaitPointerEvent(PointerEventPass.Initial)
                        val mouseChange = event.changes.firstOrNull { it.type == PointerType.Mouse }
                        when (event.type) {
                            PointerEventType.Enter, PointerEventType.Move -> {
                                if (mouseChange != null) {
                                    pointerPosition.value = mouseChange.position
                                    mouseOverState.value = true
                                }
                            }

                            PointerEventType.Exit -> {
                                if (mouseChange != null) mouseOverState.value = false
                            }

                            else -> {
                                if (mouseChange != null) pointerPosition.value = mouseChange.position
                            }
                        }
                        if (event.changes.any { it.type != PointerType.Mouse && it.pressed }) {
                            mouseOverState.value = false
                        }
                    }
                }
            },
    ) {
        LazyRow(
            state = listState,
            contentPadding = padding,
            horizontalArrangement = Arrangement.spacedBy(ROW_ARROW_GAP),
            modifier = Modifier.fillMaxWidth().wrapContentHeight(),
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
                        takesClicks = previousSide.takesClicks,
                        hovered = hoveredDirection == RowArrowDirection.Previous,
                        onClick = { step(RowArrowDirection.Previous) },
                        alpha = previousSide.alpha,
                        size = buttonSize,
                        modifier = Modifier
                            .align(Alignment.CenterStart)
                            .absoluteOffset(x = startOffset),
                    )
                }
                if (nextSide.shown) {
                    RowArrowButton(
                        direction = RowArrowDirection.Next,
                        enabled = nextSide.enabled,
                        takesClicks = nextSide.takesClicks,
                        hovered = hoveredDirection == RowArrowDirection.Next,
                        onClick = { step(RowArrowDirection.Next) },
                        alpha = nextSide.alpha,
                        size = buttonSize,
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
    val enabled: Boolean,
    val takesClicks: Boolean,
    val shown: Boolean,
    val alpha: () -> Float,
)

@Composable
private fun rememberRowArrowSide(
    enabled: Boolean,
    hovered: Boolean,
    mouseOverRow: Boolean,
    animationScale: Float,
    label: String,
): RowArrowSide {
    val hold = remember { ArrowHold() }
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
        shown = target || keep.value,
        alpha = { alphaState.value },
    )
}
