package net.sigmabeta.sage.ui.list

import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.VisibilityThreshold
import androidx.compose.animation.core.spring
import androidx.compose.foundation.gestures.ScrollableState
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.staggeredgrid.LazyStaggeredGridState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.util.fastAny

/** The same spring `Modifier.animateItem()` uses by default. */
private val DefaultRowPlacementSpec: FiniteAnimationSpec<IntOffset> = spring(
    stiffness = Spring.StiffnessMediumLow,
    visibilityThreshold = IntOffset.VisibilityThreshold,
)

/**
 * Chooses the placement animation of one row in a lazy layout: the `animateItem()` default, or none
 * while the layout scrolls and while the row has focus but is out of view.
 *
 * Compose keeps a focused row composed after it leaves the viewport, but does not count the scroll
 * offset as part of that row's position. With a placement animation it would slide across the rows
 * in view on its way to a place that is off-screen. The second condition is needed because the first
 * step of a scroll is laid out before the row can recompose and see that a scroll is in progress.
 *
 * The row recomposes only when [spec] may change: when a scroll starts or stops. Which rows are in
 * view changes on scroll frames, but only a focused row looks at that, through a derived state.
 */
@Stable
internal class RowPlacement(
    private val scrollState: ScrollableState,
    private val isInView: () -> Boolean,
) {
    private var hasFocus by mutableStateOf(false)
    private val isFocusedOutOfView by derivedStateOf { hasFocus && !isInView() }

    /** What to pass to `animateItem()` as its placement animation. */
    val spec: FiniteAnimationSpec<IntOffset>?
        get() = if (scrollState.isScrollInProgress || isFocusedOutOfView) null else DefaultRowPlacementSpec

    /** Goes on the row this places, to follow its focus. */
    val modifier: Modifier = Modifier.onFocusChanged { hasFocus = it.hasFocus }
}

@Composable
internal fun rememberRowPlacement(state: LazyListState, key: Any): RowPlacement = remember(state, key) {
    RowPlacement(state) { state.layoutInfo.visibleItemsInfo.fastAny { it.key == key } }
}

@Composable
internal fun rememberRowPlacement(state: LazyGridState, key: Any): RowPlacement = remember(state, key) {
    RowPlacement(state) { state.layoutInfo.visibleItemsInfo.fastAny { it.key == key } }
}

@Composable
internal fun rememberRowPlacement(state: LazyStaggeredGridState, key: Any): RowPlacement = remember(state, key) {
    RowPlacement(state) { state.layoutInfo.visibleItemsInfo.fastAny { it.key == key } }
}
