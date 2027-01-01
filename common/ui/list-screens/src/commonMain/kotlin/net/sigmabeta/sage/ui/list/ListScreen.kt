package net.sigmabeta.sage.ui.list

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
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
 * drop it from its state. Pass [scrollPosition] to start at a caller-owned position on the first
 * layout and keep it up to date as the list scrolls.
 */
@Composable
fun ListScreen(
    state: ListStateActual,
    actionSink: ActionSink,
    showDebug: Boolean,
    sideMargin: Dp,
    modifier: Modifier,
    scrollRequest: ListScrollRequest? = null,
    onScrollRequestHandled: (ListScrollRequest) -> Unit = {},
    scrollPosition: ListScrollPosition? = null,
    itemContent: @Composable (model: ListModel, sink: ActionSink, debug: Boolean, modifier: Modifier, padding: PaddingValues) -> Unit,
) {
    val items = state.listItems
    val keys = remember(items) { items.map { it.dataId } }
    state.title.title?.let { title -> LaunchedEffect(title) { actionSink.sendAction(SageAction.Resume) } }
    val scrollPositionOwner = rememberListScrollPositionOwner(scrollPosition)
    val listState = rememberListStateFor(scrollPosition)
    val onScrollCarriedOut: () -> Unit = { scrollPosition.finishWaitingFor(scrollPositionOwner) }
    ListScrollPositionEffect(
        position = scrollPosition,
        owner = scrollPositionOwner,
        itemCount = items.size,
        index = { listState.firstVisibleItemIndex },
        offset = { listState.firstVisibleItemScrollOffset },
        requestScrollTo = { index, offset -> listState.requestScrollToItem(index, offset) },
        isScrollInProgress = { listState.isScrollInProgress },
    )
    val scrollToRowState = remember(listState) { listState.asScrollToRowState() }
    val focusState = remember(listState) { RowFocusState() }
    val layoutPasses = remember(listState) { LayoutPassState() }
    val paginated = state.paginationType != PaginationType.None
    val requestSignal = remember(listState, paginated) { if (paginated) ScrollRequestSignal() else null }
    if (paginated) {
        val paginationState = remember(listState) { listState.asPaginationState() }
        PaginationEffects(paginationState, items, actionSink, requestSignal)
    } else {
        val prependState = remember(listState) { listState.asPrependState() }
        KeepStartOnPrepend(prependState, keys)
        if (state.staysAtBottom) {
            val stayAtBottomState = remember(listState) { listState.asStayAtBottomState() }
            StayAtBottom(stayAtBottomState, keys)
        }
    }
    ScrollToRowEffect(
        scrollToRowState,
        keys,
        scrollRequest,
        focusState,
        layoutPasses,
        requestSignal,
        onScrollRequestHandled,
        onCarriedOut = onScrollCarriedOut,
    )
    val consumedInsets = rememberConsumedWindowInsets()
    val contentPadding = listContentPadding(consumedWindowInsets = consumedInsets.insets)

    ListBody(
        listState,
        items,
        actionSink,
        showDebug,
        sideMargin,
        modifier,
        contentPadding,
        consumedInsets,
        focusState,
        layoutPasses,
        itemContent,
    )
}

@Composable
private fun ListBody(
    listState: LazyListState,
    items: List<ListModel>,
    actionSink: ActionSink,
    showDebug: Boolean,
    sideMargin: Dp,
    modifier: Modifier,
    contentPadding: PaddingValues,
    consumedInsets: ConsumedWindowInsetsState,
    focusState: RowFocusState,
    layoutPasses: LayoutPassState,
    itemContent: @Composable (model: ListModel, sink: ActionSink, debug: Boolean, modifier: Modifier, padding: PaddingValues) -> Unit,
) {
    KeepEditTextDrafts(items, actionSink) {
        LazyColumn(
            state = listState,
            contentPadding = contentPadding,
            modifier = modifier
                .fillMaxSize()
                .then(consumedInsets.modifier)
                .trackLayoutPasses(layoutPasses)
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
