package net.sigmabeta.sage.ui.list

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import net.sigmabeta.sage.components.ListModel
import sh.calvin.reorderable.ReorderableItem

/**
 * A single-column list whose rows can be reordered by dragging a handle, without the screen
 * scaffolding of [ReorderableScreen]: it sizes and pads itself from [modifier] and [contentPadding].
 *
 * Each row is keyed by `dataId`, and [itemContent] is given the row, an `isDragging` flag for lift
 * styling, and the `Modifier` to attach to the drag affordance (the reorderable library never
 * appears in the signature). Dragging gives a haptic tick at pickup and at drop.
 *
 * @param leadingContent non-reorderable rows placed before the reorderable ones; the number of
 * lazy items it adds must equal the `leadingItemCount` the [state] was created with.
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

    LazyColumn(
        state = state.listState,
        contentPadding = contentPadding,
        modifier = modifier,
    ) {
        leadingContent()
        items(
            items = state.items,
            key = { it.dataId },
            contentType = { it.layoutId() },
        ) { item ->
            ReorderableItem(state.reorderState, key = item.dataId) { isDragging ->
                // The library's handle keeps the first callbacks it is given for as long as the row
                // stays composed, so these must look up the current state when they are called.
                val onDragStarted by rememberUpdatedState {
                    state.dragStarted(item)
                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                }
                val onDragStopped by rememberUpdatedState {
                    state.dragStopped()
                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                }
                val dragHandle = Modifier.draggableHandle(
                    onDragStarted = { onDragStarted() },
                    onDragStopped = { onDragStopped() },
                )

                itemContent(item, isDragging, dragHandle)
            }
        }
    }
}
