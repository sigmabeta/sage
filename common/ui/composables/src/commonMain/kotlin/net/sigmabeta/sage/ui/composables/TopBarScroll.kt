package net.sigmabeta.sage.ui.composables

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.TopAppBarScrollBehavior
import androidx.compose.material3.TopAppBarState
import androidx.compose.material3.rememberTopAppBarState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.nestedScroll

/** How long a collapsed top bar takes to expand again, before [LocalAnimationScale] stretches it. */
const val BASE_TOP_BAR_EXPAND_MILLIS: Int = 300

/**
 * The collapse state of a [SageTopBar]: how far the bar has scrolled away, and the means to bring it
 * back. Create one with [rememberTopBarScroll], hand it to the bar and to
 * [topBarNestedScroll] on whatever should drive the collapse.
 *
 * Wraps Material's scroll behaviour so apps do not need an experimental opt-in to hold one.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Stable
class TopBarScroll internal constructor(
    internal val state: TopAppBarState,
    internal val behavior: TopAppBarScrollBehavior,
) {
    /** 0 when the bar is fully shown, 1 when it has scrolled completely away. */
    val collapsedFraction: Float get() = state.collapsedFraction

    internal val nestedScrollConnection: NestedScrollConnection get() = behavior.nestedScrollConnection

    /** Shows the bar fully, immediately. */
    fun snapToExpanded() {
        state.contentOffset = 0f
        state.heightOffset = 0f
    }

    /**
     * Shows the bar fully, animating from wherever it is now over [durationMillis]. Cancelling the
     * caller stops the animation where it is, so a second call continues from the current height.
     * A non-positive duration snaps.
     */
    suspend fun animateToExpanded(durationMillis: Int) {
        state.contentOffset = 0f
        if (durationMillis <= 0) {
            state.heightOffset = 0f
            return
        }
        animate(
            initialValue = state.heightOffset,
            targetValue = 0f,
            animationSpec = tween(durationMillis, easing = FastOutSlowInEasing),
        ) { value, _ -> state.heightOffset = value }
    }
}

/** Remembers a [TopBarScroll] whose bar collapses as content scrolls and returns on any scroll back. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun rememberTopBarScroll(): TopBarScroll {
    val state = rememberTopAppBarState()
    val behavior = TopAppBarDefaults.enterAlwaysScrollBehavior(state)
    return remember(state, behavior) { TopBarScroll(state, behavior) }
}

/** Lets scrolling inside this node's subtree collapse and reveal the bar held by [scroll]. */
fun Modifier.topBarNestedScroll(scroll: TopBarScroll): Modifier =
    nestedScroll(scroll.nestedScrollConnection)

/**
 * Brings a collapsed bar back whenever [routeKey] changes — a tab switch, a push or a pop.
 *
 * The first composition does nothing, and neither does a recomposition with the same key. The
 * animation lasts [BASE_TOP_BAR_EXPAND_MILLIS] stretched by [LocalAnimationScale]; at scale 0 the
 * bar snaps. A change while the bar is still expanding restarts from its current height.
 */
@Composable
fun ReExpandTopBarOnRouteChange(scroll: TopBarScroll, routeKey: Any?) {
    val scale = LocalAnimationScale.current
    val handled = remember { arrayOf(routeKey) }
    LaunchedEffect(routeKey) {
        if (handled[0] == routeKey) return@LaunchedEffect
        handled[0] = routeKey
        val millis = if (scale <= 0f) 0 else scaledMillis(BASE_TOP_BAR_EXPAND_MILLIS, scale)
        scroll.animateToExpanded(millis)
    }
}
