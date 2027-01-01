package net.sigmabeta.sage.ui.list

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import net.sigmabeta.sage.appcomm.ActionSink
import net.sigmabeta.sage.appcomm.SageAction
import net.sigmabeta.sage.components.ListModel
import net.sigmabeta.sage.list.ListStateActual
import net.sigmabeta.sage.ui.composables.KeepEditTextDrafts

/**
 * Single-column sibling of [ListScreen] / [GridScreen] whose rows can be reordered by drag.
 *
 * Reorder is relational, so it can't live in an individual row: this screen owns the
 * [androidx.compose.foundation.lazy.LazyListState] and the drag orchestration (via
 * sh.calvin.reorderable), and hands each row a ready-made [Modifier] to attach to its drag
 * handle plus an `isDragging` flag for lift styling. The row composables themselves stay
 * library-agnostic — `itemContent` exposes only `Modifier`/`Boolean`, never a reorderable type,
 * so the dependency remains an `implementation` detail of this module.
 *
 * **Order ownership.** The caller's reducer is the source of truth: a completed drag emits a
 * single [SageAction.Reorder] (net from→to), and the reducer re-emits `state.listItems` in the
 * new order. To keep the drag itself smooth without round-tripping every frame, this screen
 * mirrors `listItems` into a local snapshot list it mutates live; that mirror is rebuilt from
 * `state.listItems` whenever the reducer emits, so the reducer always wins. A cancelled drag emits
 * nothing and puts the rows back.
 *
 * @param fixedItemCount how many rows at the start of `state.listItems` stay where they are, such as the
 * actions above the entries of an edit screen: they can't be dragged, and no row can be dragged onto or
 * above them. [SageAction.Reorder] counts positions in the whole of `state.listItems`, these rows included.
 */
@Composable
fun ReorderableScreen(
    state: ListStateActual,
    actionSink: ActionSink,
    showDebug: Boolean,
    sideMargin: Dp,
    modifier: Modifier,
    fixedItemCount: Int = 0,
    itemContent: @Composable (
        model: ListModel,
        sink: ActionSink,
        debug: Boolean,
        isDragging: Boolean,
        dragHandle: Modifier,
        modifier: Modifier,
        padding: PaddingValues,
    ) -> Unit,
) {
    val title = state.title

    if (title.title != null) {
        LaunchedEffect(title.title) {
            actionSink.sendAction(SageAction.Resume)
        }
    }

    // The state mirrors state.listItems and is rebuilt whenever the reducer emits, so the reducer
    // remains the source of truth; a completed drag emits one net Reorder on drop.
    val reorderState = rememberReorderableListState(
        source = state.listItems,
        onReorder = { from, to -> actionSink.sendAction(SageAction.Reorder(from, to)) },
        fixedItemCount = fixedItemCount,
    )

    val consumedInsets = rememberConsumedWindowInsets()

    KeepEditTextDrafts(state.listItems, actionSink) {
        ReorderableColumn(
            state = reorderState,
            contentPadding = listContentPadding(consumedWindowInsets = consumedInsets.insets),
            modifier = modifier
                .fillMaxSize()
                .then(consumedInsets.modifier),
        ) { item, isDragging, dragHandle ->
            itemContent(
                item,
                actionSink,
                showDebug,
                isDragging,
                dragHandle,
                Modifier,
                PaddingValues(horizontal = sideMargin),
            )
        }
    }
}
