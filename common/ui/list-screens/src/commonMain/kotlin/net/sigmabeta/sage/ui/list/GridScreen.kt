package net.sigmabeta.sage.ui.list

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.staggeredgrid.LazyVerticalStaggeredGrid
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridCells
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridItemSpan
import androidx.compose.foundation.lazy.staggeredgrid.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.collections.immutable.toImmutableList
import net.sigmabeta.sage.appcomm.ActionSink
import net.sigmabeta.sage.appcomm.SageAction
import net.sigmabeta.sage.components.HorizontalScrollerListModel
import net.sigmabeta.sage.components.ListModel
import net.sigmabeta.sage.components.SectionListModel
import net.sigmabeta.sage.list.ListScrollRequest
import net.sigmabeta.sage.list.ListStateActual
import net.sigmabeta.sage.list.PaginationType
import net.sigmabeta.sage.ui.composables.KeepEditTextDrafts
import net.sigmabeta.sage.ui.composables.KeepStartOnPrepend
import net.sigmabeta.sage.ui.composables.animatedRowModifier
import net.sigmabeta.sage.ui.composables.asPrependState

/**
 * Grid screen for [state], regular or staggered. Pass [scrollRequest] to bring the cell with its
 * `dataId` into view (and optionally focus it); [onScrollRequestHandled] is told once the request
 * is carried out or dropped, so the caller can drop it from its state. Pass [scrollPosition] to
 * start at a caller-owned position on the first layout and keep it up to date as the grid scrolls.
 */
@Composable
@Suppress("MagicNumber", "LongMethod")
fun GridScreen(
    state: ListStateActual,
    actionSink: ActionSink,
    showDebug: Boolean,
    numberOfColumns: Int,
    staggered: Boolean,
    allowHorizScroller: Boolean,
    sideMargin: Dp,
    modifier: Modifier,
    scrollRequest: ListScrollRequest? = null,
    onScrollRequestHandled: (ListScrollRequest) -> Unit = {},
    scrollPosition: ListScrollPosition? = null,
    itemContent: @Composable (model: ListModel, sink: ActionSink, debug: Boolean, modifier: Modifier, padding: PaddingValues) -> Unit,
) {
    val title = state.title
    val items = state.listItems
    val scrollPositionOwner = rememberListScrollPositionOwner(scrollPosition)
    val onScrollCarriedOut: () -> Unit = {
        if (scrollPositionOwner != null && scrollPosition != null) {
            scrollPosition.finishWaiting(scrollPositionOwner)
        }
    }

    if (title.title != null) {
        LaunchedEffect(title.title) {
            actionSink.sendAction(SageAction.Resume)
        }
    }

    val unrolledItems = items.map { topLevelItem ->
        return@map if (topLevelItem is SectionListModel) {
            if (topLevelItem.dontUnroll) {
                return@map topLevelItem
            }

            val horizontalScrollers = topLevelItem.sectionItems.filterIsInstance<HorizontalScrollerListModel>()

            if (horizontalScrollers.isNotEmpty()) {
                val otherItems = topLevelItem.sectionItems.filter { it !is HorizontalScrollerListModel }
                val flattenedItems = otherItems + horizontalScrollers.map { it.scrollingItems }.flatten()

                topLevelItem.copy(sectionItems = flattenedItems.toImmutableList())
            } else {
                topLevelItem
            }
        } else {
            topLevelItem
        }
    }

    val keys = remember(items) { unrolledItems.map { it.dataId } }

    val consumedInsets = rememberConsumedWindowInsets()

    if (staggered) {
        val (contentPadding, itemPadding, arrangement) = if (allowHorizScroller) {
            Triple(
                0.dp,
                sideMargin / 2,
                Arrangement.spacedBy(0.dp)
            )
        } else {
            Triple(
                sideMargin,
                0.dp,
                Arrangement.spacedBy(32.dp)
            )
        }

        val contentPaddingWithInsets = listContentPadding(
            sideMargin = contentPadding,
            consumedWindowInsets = consumedInsets.insets,
        )

        val staggeredState = rememberStaggeredGridStateFor(scrollPosition)
        ListScrollPositionEffect(
            position = scrollPosition,
            owner = scrollPositionOwner,
            itemCount = unrolledItems.size,
            index = { staggeredState.firstVisibleItemIndex },
            offset = { staggeredState.firstVisibleItemScrollOffset },
            requestScrollTo = { index, offset -> staggeredState.requestScrollToItem(index, offset) },
            isScrollInProgress = { staggeredState.isScrollInProgress },
        )
        val scrollToRowState = remember(staggeredState) { staggeredState.asScrollToRowState() }
        val focusState = remember(staggeredState) { RowFocusState() }
        val layoutPasses = remember(staggeredState) { LayoutPassState() }

        if (state.paginationType == PaginationType.None) {
            val prependState = remember(staggeredState) { staggeredState.asPrependState() }
            KeepStartOnPrepend(prependState, keys)
        }

        ScrollToRowEffect(
            scrollToRowState,
            keys,
            scrollRequest,
            focusState,
            layoutPasses,
            null,
            onScrollRequestHandled,
            onCarriedOut = onScrollCarriedOut,
        )

        KeepEditTextDrafts(items, actionSink) {
            LazyVerticalStaggeredGrid(
                state = staggeredState,
                contentPadding = contentPaddingWithInsets,
                columns = StaggeredGridCells.Fixed(numberOfColumns),
                horizontalArrangement = arrangement,
                modifier = modifier
                    .fillMaxSize()
                    .then(consumedInsets.modifier)
                    .trackLayoutPasses(layoutPasses)
            ) {
                items(
                    items = unrolledItems,
                    key = { it.dataId },
                    contentType = { it.layoutId() },
                    span = {
                        if (it.columns < 1) {
                            StaggeredGridItemSpan.FullLine
                        } else {
                            StaggeredGridItemSpan.SingleLane
                        }
                    }
                ) {
                    itemContent(
                        it,
                        actionSink,
                        showDebug,
                        animatedRowModifier(staggeredState, it.dataId)
                            .then(focusState.modifierFor(it.dataId)),
                        PaddingValues(horizontal = itemPadding),
                    )
                }
            }
        }
    } else {
        val contentPaddingWithInsets = listContentPadding(
            sideMargin = sideMargin,
            consumedWindowInsets = consumedInsets.insets,
        )

        val gridState = rememberGridStateFor(scrollPosition)
        ListScrollPositionEffect(
            position = scrollPosition,
            owner = scrollPositionOwner,
            itemCount = unrolledItems.size,
            index = { gridState.firstVisibleItemIndex },
            offset = { gridState.firstVisibleItemScrollOffset },
            requestScrollTo = { index, offset -> gridState.requestScrollToItem(index, offset) },
            isScrollInProgress = { gridState.isScrollInProgress },
        )
        val scrollToRowState = remember(gridState) { gridState.asScrollToRowState() }
        val focusState = remember(gridState) { RowFocusState() }
        val layoutPasses = remember(gridState) { LayoutPassState() }
        val paginated = state.paginationType != PaginationType.None
        val requestSignal = remember(gridState, paginated) {
            if (paginated) ScrollRequestSignal() else null
        }

        if (paginated) {
            val paginationState = remember(gridState) { gridState.asPaginationState() }
            PaginationEffects(paginationState, unrolledItems, actionSink, requestSignal)
        } else {
            val prependState = remember(gridState) { gridState.asPrependState() }
            KeepStartOnPrepend(prependState, keys)
            if (state.staysAtBottom) {
                val stayAtBottomState = remember(gridState) { gridState.asStayAtBottomState() }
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

        KeepEditTextDrafts(items, actionSink) {
            LazyVerticalGrid(
                state = gridState,
                contentPadding = contentPaddingWithInsets,
                columns = GridCells.Fixed(numberOfColumns),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = modifier
                    .fillMaxSize()
                    .then(consumedInsets.modifier)
                    .trackLayoutPasses(layoutPasses)
            ) {
                items(
                    items = unrolledItems,
                    key = { it.dataId },
                    contentType = { it.layoutId() },
                    span = {
                        if (it.columns < 1) {
                            GridItemSpan(maxLineSpan)
                        } else {
                            GridItemSpan(it.columns)
                        }
                    }
                ) {
                    itemContent(
                        it,
                        actionSink,
                        showDebug,
                        animatedRowModifier(gridState, it.dataId)
                            .then(focusState.modifierFor(it.dataId)),
                        PaddingValues(),
                    )
                }
            }
        }
    }
}
