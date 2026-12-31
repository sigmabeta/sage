package net.sigmabeta.sage.ui.list

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import net.sigmabeta.sage.appcomm.ActionSink
import net.sigmabeta.sage.appcomm.SageAction
import net.sigmabeta.sage.components.ListModel
import net.sigmabeta.sage.list.ListScrollRequest
import net.sigmabeta.sage.list.ListStateActual
import net.sigmabeta.sage.list.PaginationType
import net.sigmabeta.sage.ui.composables.KeepEditTextDrafts
import net.sigmabeta.sage.ui.composables.KeepStartOnPrepend
import net.sigmabeta.sage.ui.composables.animatedRowModifier
import net.sigmabeta.sage.ui.composables.asPrependState

/**
 * Single-column `LazyColumn` list screen for [state].
 *
 * Pass [scrollRequest] to bring the row with its `dataId` into view (and optionally focus it);
 * [onScrollRequestHandled] is told once the request is carried out or dropped, so the caller can
 * drop it from its state.
 */
@Composable
fun ListScreen(
    state: ListStateActual,
    actionSink: ActionSink,
    showDebug: Boolean,
    sideMargin: Dp,
    modifier: Modifier,
    itemContent: @Composable (model: ListModel, sink: ActionSink, debug: Boolean, modifier: Modifier, padding: PaddingValues) -> Unit,
) {
    ListScreen(
        state = state,
        actionSink = actionSink,
        showDebug = showDebug,
        sideMargin = sideMargin,
        modifier = modifier,
        scrollRequest = null,
        itemContent = itemContent,
    )
}

@Composable
fun ListScreen(
    state: ListStateActual,
    actionSink: ActionSink,
    showDebug: Boolean,
    sideMargin: Dp,
    modifier: Modifier,
    scrollRequest: ListScrollRequest?,
    onScrollRequestHandled: (ListScrollRequest) -> Unit = {},
    itemContent: @Composable (model: ListModel, sink: ActionSink, debug: Boolean, modifier: Modifier, padding: PaddingValues) -> Unit,
) {
    val title = state.title
    val items = state.listItems
    val keys = remember(items) { items.map { it.dataId } }

    if (title.title != null) {
        LaunchedEffect(title.title) {
            actionSink.sendAction(SageAction.Resume)
        }
    }

    val listState = rememberLazyListState()
    val scrollToRowState = remember(listState) { listState.asScrollToRowState() }
    val focusState = remember(listState) { RowFocusState() }

    if (state.paginationType != PaginationType.None) {
        val paginationState = remember(listState) { listState.asPaginationState() }
        PaginationEffects(paginationState, items, actionSink)
    } else {
        val prependState = remember(listState) { listState.asPrependState() }
        KeepStartOnPrepend(prependState, keys)
        if (state.staysAtBottom) {
            val stayAtBottomState = remember(listState) { listState.asStayAtBottomState() }
            StayAtBottom(stayAtBottomState, keys)
        }
    }

    ScrollToRowEffect(scrollToRowState, keys, scrollRequest, focusState, onScrollRequestHandled)

    val consumedInsets = rememberConsumedWindowInsets()
    val contentPadding = listContentPadding(consumedWindowInsets = consumedInsets.insets)

    KeepEditTextDrafts(items, actionSink) {
        LazyColumn(
            state = listState,
            contentPadding = contentPadding,
            modifier = modifier
                .fillMaxSize()
                .then(consumedInsets.modifier)
        ) {
            items(
                items = items,
                key = { it.dataId },
                contentType = { it.layoutId() }
            ) {
                itemContent(
                    it,
                    actionSink,
                    showDebug,
                    animatedRowModifier(listState, it.dataId).then(focusState.modifierFor(it.dataId)),
                    PaddingValues(horizontal = sideMargin),
                )
            }
        }
    }
}
