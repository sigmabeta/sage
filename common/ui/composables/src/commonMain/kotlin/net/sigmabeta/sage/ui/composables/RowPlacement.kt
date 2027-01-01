package net.sigmabeta.sage.ui.composables

import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.VisibilityThreshold
import androidx.compose.animation.core.spring
import androidx.compose.foundation.gestures.ScrollableState
import androidx.compose.foundation.lazy.LazyItemScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.LazyGridItemScope
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.staggeredgrid.LazyStaggeredGridItemScope
import androidx.compose.foundation.lazy.staggeredgrid.LazyStaggeredGridState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusEventModifierNode
import androidx.compose.ui.focus.FocusState
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.platform.InspectorInfo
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
private class RowPlacement(
    private val scrollState: ScrollableState,
    private val isInView: () -> Boolean,
) {
    private var focusedNodes by mutableIntStateOf(0)
    private val isFocusedOutOfView by derivedStateOf { focusedNodes > 0 && !isInView() }

    /** What to pass to `animateItem()` as its placement animation. */
    val spec: FiniteAnimationSpec<IntOffset>?
        get() = if (scrollState.isScrollInProgress || isFocusedOutOfView) null else DefaultRowPlacementSpec

    /**
     * Goes on the row this places, to follow its focus and to keep the list still when the row is pressed.
     * A row may put it on several of its nodes.
     */
    val modifier: Modifier = RowFocusElement(this).staysWhenPressed()

    fun onNodeFocusChanged(hasFocus: Boolean) {
        focusedNodes += if (hasFocus) 1 else -1
    }
}

private data class RowFocusElement(private val placement: RowPlacement) : ModifierNodeElement<RowFocusNode>() {
    override fun create() = RowFocusNode(placement)

    override fun update(node: RowFocusNode) = node.moveTo(placement)

    override fun InspectorInfo.inspectableProperties() {
        name = "rowFocus"
    }
}

/**
 * Tells [placement] when this node gains or loses focus. Each node reports only its own changes, so
 * an unfocused node that joins the row does not hide the focus of another.
 */
private class RowFocusNode(private var placement: RowPlacement) :
    Modifier.Node(),
    FocusEventModifierNode {
    private var hasFocus = false

    override fun onFocusEvent(focusState: FocusState) = report(focusState.hasFocus)

    override fun onDetach() = report(false)

    fun moveTo(newPlacement: RowPlacement) {
        val hadFocus = hasFocus
        report(false)
        placement = newPlacement
        report(hadFocus)
    }

    private fun report(newHasFocus: Boolean) {
        if (newHasFocus == hasFocus) return
        hasFocus = newHasFocus
        placement.onNodeFocusChanged(newHasFocus)
    }
}

/**
 * The modifier for one row of a lazy list: `animateItem()` with its default animations, except that a
 * focused row does not slide over the others when it scrolls out of view, and that rows come, move and go in one step
 * when the app's animation scale is 0 or the browser asks for less motion. A press on the row gives it the
 * focus without scrolling the list, provided that the list has [watchPresses].
 *
 * [state] must be the state of the list this row is in, and [key] the row's item key. Call it once per
 * item, directly in the item's content.
 */
@Composable
fun LazyItemScope.animatedRowModifier(state: LazyListState, key: Any): Modifier {
    val placement = remember(state, key) {
        RowPlacement(state) { state.layoutInfo.visibleItemsInfo.fastAny { it.key == key } }
    }
    return if (isAnimationOff()) {
        placement.modifier.animateItem(fadeInSpec = null, placementSpec = null, fadeOutSpec = null)
    } else {
        placement.modifier.animateItem(placementSpec = placement.spec)
    }
}

/** [animatedRowModifier] for one cell of a lazy grid. */
@Composable
fun LazyGridItemScope.animatedRowModifier(state: LazyGridState, key: Any): Modifier {
    val placement = remember(state, key) {
        RowPlacement(state) { state.layoutInfo.visibleItemsInfo.fastAny { it.key == key } }
    }
    return if (isAnimationOff()) {
        placement.modifier.animateItem(fadeInSpec = null, placementSpec = null, fadeOutSpec = null)
    } else {
        placement.modifier.animateItem(placementSpec = placement.spec)
    }
}

/** [animatedRowModifier] for one cell of a lazy staggered grid. */
@Composable
fun LazyStaggeredGridItemScope.animatedRowModifier(state: LazyStaggeredGridState, key: Any): Modifier {
    val placement = remember(state, key) {
        RowPlacement(state) { state.layoutInfo.visibleItemsInfo.fastAny { it.key == key } }
    }
    return if (isAnimationOff()) {
        placement.modifier.animateItem(fadeInSpec = null, placementSpec = null, fadeOutSpec = null)
    } else {
        placement.modifier.animateItem(placementSpec = placement.spec)
    }
}
