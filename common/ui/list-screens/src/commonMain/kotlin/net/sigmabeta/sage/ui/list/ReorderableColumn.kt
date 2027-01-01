package net.sigmabeta.sage.ui.list

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import kotlinx.coroutines.launch
import net.sigmabeta.sage.components.ListModel
import net.sigmabeta.sage.ui.composables.staysWhenPressed
import net.sigmabeta.sage.ui.composables.watchPresses
import sh.calvin.reorderable.ReorderableItem

/**
 * A single-column list whose rows can be reordered by dragging a handle, without the screen
 * scaffolding of [ReorderableScreen]: it sizes and pads itself from [modifier] and [contentPadding].
 *
 * Each row is keyed by `dataId`, and [itemContent] is given the row, an `isDragging` flag for lift
 * styling, and the `Modifier` to attach to the drag affordance (the reorderable library never
 * appears in the signature). For the state's fixed rows that `Modifier` does nothing. Dragging gives a
 * haptic tick at pickup and at drop.
 * A drag that is cancelled, by the system or by another gesture, puts the rows back without a tick.
 *
 * @param leadingContent non-reorderable rows placed before the reorderable ones; the number of
 * lazy items it adds must equal the `leadingItemCount` the [state] was created with.
 * Clickable ones need [staysWhenPressed], which the reorderable rows have, to keep the list still when pressed.
 */
@Composable
fun <T : ListModel> ReorderableColumn(
    state: ReorderableListState<T>,
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(),
    leadingContent: LazyListScope.() -> Unit = {},
    itemContent: @Composable (item: T, isDragging: Boolean, dragHandle: Modifier) -> Unit,
) {
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()

    LazyColumn(
        state = state.listState,
        contentPadding = contentPadding,
        modifier = modifier.watchPresses(),
    ) {
        leadingContent()
        itemsIndexed(
            items = state.items,
            key = { _, item -> item.dataId },
            contentType = { _, item -> item.layoutId() },
        ) { index, item ->
            ReorderableItem(
                state = state.reorderState,
                key = item.dataId,
                modifier = Modifier.staysWhenPressed(),
                enabled = state.isDropTarget(index),
            ) { isDragging ->
                val dragCancel = remember { ReorderableDragCancel() }
                // The library's handle keeps the first callbacks it is given for as long as the row
                // stays composed, so these must look up the current state when they are called.
                val onDragStarted by rememberUpdatedState {
                    state.dragStarted(item)
                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                }
                val onDragStopped by rememberUpdatedState {
                    // A release can land while the library is still scrolling a partly hidden
                    // row into view; its start coroutine would then mark the row dragged after
                    // the stop. That row was never composed as dragging. Taking the list's scroll
                    // cancels that start, and the row still scrolls fully into view. A drag that
                    // did start has isDragging set, so its slot ending partly above the edge is
                    // left alone.
                    if (!isDragging) {
                        state.listState.layoutInfo.visibleItemsInfo
                            .firstOrNull { it.key == item.dataId && it.offset < 0 }
                            ?.let { pending ->
                                val listState = state.listState
                                scope.launch {
                                    listState.scroll { }
                                    listState.animateScrollToItem(pending.index)
                                }
                            }
                    }
                    if (dragCancel.isCancelled) {
                        state.dragCancelled()
                    } else {
                        state.dragStopped()
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                    }
                }
                val dragHandle = Modifier.draggableHandle(
                    onDragStarted = { onDragStarted() },
                    onDragStopped = { onDragStopped() },
                ).observeDragCancel(dragCancel)

                itemContent(item, isDragging, if (state.isFixed(index)) Modifier else dragHandle)
            }
        }
    }
}
