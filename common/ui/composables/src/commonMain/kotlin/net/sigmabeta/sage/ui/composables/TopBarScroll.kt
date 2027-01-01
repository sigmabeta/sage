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
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.unit.Velocity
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

    /** How many [holdTopBar] nodes are attached. */
    internal var holds = 0

    /** The behaviour's own connection, except that nothing moves the bar while it is held. */
    internal val nestedScrollConnection: NestedScrollConnection = object : NestedScrollConnection {
        override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset =
            if (holds > 0) Offset.Zero else behavior.nestedScrollConnection.onPreScroll(available, source)

        override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset =
            if (holds > 0) {
                Offset.Zero
            } else {
                behavior.nestedScrollConnection.onPostScroll(consumed, available, source)
            }

        override suspend fun onPreFling(available: Velocity): Velocity =
            if (holds > 0) Velocity.Zero else behavior.nestedScrollConnection.onPreFling(available)

        override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity =
            if (holds > 0) Velocity.Zero else behavior.nestedScrollConnection.onPostFling(consumed, available)
    }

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

/**
 * This spec run [scale] times slower. A spring keeps its damping and threshold and takes its
 * stiffness over scale squared, as SAGE's transitions do (see [scaledStiffness]); a tween's duration and delay are
 * multiplied; any other spec, and a scale of one, are returned unchanged.
 */
internal fun AnimationSpec<Float>.scaledBy(scale: Float): AnimationSpec<Float> = when {
    scale == DEFAULT_ANIMATION_SCALE -> this

    this is SpringSpec -> SpringSpec(dampingRatio, scaledStiffness(stiffness, scale), visibilityThreshold)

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
 * Keeps scrolling from moving the bar held by [scroll] for as long as this is in the composition: put it on
 * content that is on its way out, whose list may still be moving. [TopBarScroll.animateToExpanded] and
 * [TopBarScroll.snapToExpanded] still work.
 *
 * It stops all scrolling under [topBarNestedScroll], not only what comes from inside this node, because the
 * bar hears of a scroll before any node between it and the list does. Lists still scroll; only the bar stays.
 */
fun Modifier.holdTopBar(scroll: TopBarScroll): Modifier = this then HoldTopBarElement(scroll)

private data class HoldTopBarElement(private val scroll: TopBarScroll) : ModifierNodeElement<HoldTopBarNode>() {
    override fun create() = HoldTopBarNode(scroll)

    override fun update(node: HoldTopBarNode) = node.hold(scroll)

    override fun InspectorInfo.inspectableProperties() {
        name = "holdTopBar"
    }
}

private class HoldTopBarNode(private var scroll: TopBarScroll) : Modifier.Node() {
    override fun onAttach() {
        scroll.holds++
    }

    override fun onDetach() {
        scroll.holds--
    }

    fun hold(scroll: TopBarScroll) {
        this.scroll.holds--
        this.scroll = scroll
        scroll.holds++
    }
}

/**
 * Brings a collapsed bar back on first composition and whenever [routeKey] changes — a tab switch,
 * a push or a pop. The first run matters: the bar's state is saved, so after a configuration
 * change it is restored collapsed and re-expands. A recomposition with the same key does nothing.
 *
 * The animation is the scroll behaviour's own snap spec stretched by [LocalAnimationScale]; at
 * scale 0 the bar snaps. A change while the bar is still expanding restarts from its current height.
 * Pass [reExpand] false to leave the bar as it is for this route change: a resting bar stays where it is,
 * and an expansion that is still running completes.
 */
@Composable
fun ReExpandTopBarOnRouteChange(scroll: TopBarScroll, routeKey: Any?, reExpand: Boolean = true) {
    val scale = LocalAnimationScale.current
    val last = remember { LastRoute() }
    val isNewRoute = !last.isKnown || last.routeKey != routeKey
    // Counts the route changes that expand the bar. One that does not keeps the count, and with it the
    // running effect.
    val expansions = if (isNewRoute && reExpand) last.expansions + 1 else last.expansions
    SideEffect { last.record(routeKey, expansions) }
    LaunchedEffect(expansions) {
        if (expansions > 0) scroll.animateToExpanded(scale)
    }
}

/** The route of the last composition, and how many route changes had expanded the bar by then. */
private class LastRoute {
    var isKnown = false
        private set
    var routeKey: Any? = null
        private set
    var expansions = 0
        private set

    fun record(routeKey: Any?, expansions: Int) {
        isKnown = true
        this.routeKey = routeKey
        this.expansions = expansions
    }
}
