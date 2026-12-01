package net.sigmabeta.sage.ui.composables

import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.SpringSpec
import androidx.compose.animation.core.TweenSpec
import androidx.compose.animation.core.animate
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
import kotlin.math.roundToInt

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
     * Shows the bar fully, animating from wherever it is now with the scroll behaviour's own snap
     * spec, stretched by [animationScale] (see [scaledBy]). Cancelling the caller stops the
     * animation where it is, so a second call continues from the current height. A scale of zero
     * or less, or a behaviour without a snap spec, snaps.
     */
    suspend fun animateToExpanded(animationScale: Float = DEFAULT_ANIMATION_SCALE) {
        state.contentOffset = 0f
        val spec = if (animationScale <= 0f) null else behavior.snapAnimationSpec?.scaledBy(animationScale)
        if (spec == null) {
            state.heightOffset = 0f
            return
        }
        animate(
            initialValue = state.heightOffset,
            targetValue = 0f,
            animationSpec = spec,
        ) { value, _ -> state.heightOffset = value }
    }
}

/** Smallest scale a spring is stretched by, so its stiffness stays finite as the scale nears zero. */
private const val MIN_SPRING_SCALE = 0.1f

/**
 * This spec run [scale] times slower. A spring keeps its damping and threshold and takes its
 * stiffness over scale squared, as SAGE's transitions do; a tween's duration and delay are
 * multiplied; any other spec, and a scale of one, are returned unchanged.
 */
internal fun AnimationSpec<Float>.scaledBy(scale: Float): AnimationSpec<Float> = when {
    scale == DEFAULT_ANIMATION_SCALE -> this

    this is SpringSpec -> {
        val floored = scale.coerceAtLeast(MIN_SPRING_SCALE)
        SpringSpec(dampingRatio, stiffness / (floored * floored), visibilityThreshold)
    }

    this is TweenSpec -> TweenSpec(
        durationMillis = (durationMillis * scale).roundToInt(),
        delay = (delay * scale).roundToInt(),
        easing = easing,
    )

    else -> this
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
 * Brings a collapsed bar back on first composition and whenever [routeKey] changes — a tab switch,
 * a push or a pop. The first run matters: the bar's state is saved, so after a configuration
 * change it is restored collapsed and re-expands. A recomposition with the same key does nothing.
 *
 * The animation is the scroll behaviour's own snap spec stretched by [LocalAnimationScale]; at
 * scale 0 the bar snaps. A change while the bar is still expanding restarts from its current height.
 */
@Composable
fun ReExpandTopBarOnRouteChange(scroll: TopBarScroll, routeKey: Any?) {
    val scale = LocalAnimationScale.current
    LaunchedEffect(routeKey) {
        scroll.animateToExpanded(scale)
    }
}
