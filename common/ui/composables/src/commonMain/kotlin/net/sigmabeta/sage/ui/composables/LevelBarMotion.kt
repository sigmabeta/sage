package net.sigmabeta.sage.ui.composables

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.launch

/** The specs of a Level Bar's motion at one animation scale. */
internal class LevelBarMotionSpecs(private val animationScale: Float) {
    /** For positions: the shared slide spring, without bounce. */
    val move: AnimationSpec<Float> = spring(
        stiffness = scaledStiffness(BASE_SLIDE_STIFFNESS, animationScale),
        visibilityThreshold = POSITION_THRESHOLD,
    )

    /** For opacities: the shared fades. */
    fun fadeTo(target: Float): AnimationSpec<Float> = tween(
        scaledMillis(if (target > 0f) BASE_FADE_IN_MILLIS else BASE_FADE_OUT_MILLIS, animationScale),
    )

    /** Whether changes apply at once instead of animating. */
    val instant: Boolean get() = animationScale <= 0f
}

/**
 * One animated number of a Level Bar. It starts at its first target; a new target is approached
 * from the current value, and a spring keeps its velocity.
 */
@Stable
internal class LevelBarAnimatedValue(initial: Float) {
    private val animatable = Animatable(initial)
    private var target = initial

    /** The current value. Read it only while drawing or placing, so motion does not recompose. */
    val value: Float get() = animatable.value

    /** Goes to [newTarget] at once, ending any motion, also one that is on its way there. */
    fun snapTo(scope: CoroutineScope, newTarget: Float) {
        if (newTarget == target && newTarget == value) return
        target = newTarget
        scope.launch { animatable.snapTo(newTarget) }
    }

    fun moveTo(scope: CoroutineScope, newTarget: Float, specs: LevelBarMotionSpecs) =
        animateTo(scope, newTarget, specs, specs.move)

    fun fadeTo(scope: CoroutineScope, newTarget: Float, specs: LevelBarMotionSpecs) =
        animateTo(scope, newTarget, specs, specs.fadeTo(newTarget))

    // Launched in a scope that outlives the previous target, instead of an effect keyed by the
    // target: cancelling the running animation before the next one starts would lose its velocity.
    private fun animateTo(
        scope: CoroutineScope,
        newTarget: Float,
        specs: LevelBarMotionSpecs,
        spec: AnimationSpec<Float>,
    ) {
        if (newTarget == target) return
        if (specs.instant) {
            snapTo(scope, newTarget)
        } else {
            target = newTarget
            scope.launch { animatable.animateTo(newTarget, spec) }
        }
    }
}

/** The animated values that belong to one Level, kept by its id. */
@Stable
internal class LevelBarLevelMotion(initial: LevelBarLevelValues) {
    private val end = LevelBarAnimatedValue(initial.end)
    private val crossing = LevelBarAnimatedValue(initial.crossing)
    private val shown = LevelBarAnimatedValue(initial.shown)
    private val turn = LevelBarAnimatedValue(initial.turn)

    /** How far the Level shows, for its legend item. Read it only while drawing. */
    val shownAmount: Float get() = shown.value

    fun current() = LevelBarLevelValues(
        end = end.value,
        crossing = crossing.value,
        shown = shown.value,
        turn = turn.value,
    )

    /**
     * Moves towards [target]; the crossing of a Level that is fully hidden goes there at once.
     * Nothing recomposes when a fade-out finishes, so a crossing still moving then is stopped
     * here when the Level is shown again, before its fade-in draws anything.
     */
    fun retarget(scope: CoroutineScope, target: LevelBarLevelValues, specs: LevelBarMotionSpecs) {
        end.moveTo(scope, target.end, specs)
        if (shown.value == 0f) {
            crossing.snapTo(scope, target.crossing)
        } else {
            crossing.moveTo(scope, target.crossing, specs)
        }
        shown.fadeTo(scope, target.shown, specs)
        turn.fadeTo(scope, target.turn, specs)
    }
}

/** The animated values of a whole bar, with [levels] in declared order. */
internal class LevelBarMotion(
    val levels: List<LevelBarLevelMotion>,
    val targets: LevelBarMotionTargets,
    private val scale: LevelBarAnimatedValue,
    private val divider: LevelBarAnimatedValue,
) {
    private val scaleSettled: Boolean get() = scale.value == targets.scale

    /** Whether the drawn scale reaches past the bar's end value right now. */
    val extended: Boolean get() = if (scaleSettled) targets.geometry.extended else scale.value > 1f

    /** Where the bar's end value is on the drawn scale right now. */
    val endFraction: Double
        get() = if (scaleSettled) targets.geometry.endFraction else 1.0 / scale.value.coerceAtLeast(1f)

    /** What to draw right now: the exact geometry once every value has settled. */
    fun frame(): LevelBarFrame {
        val current = levels.map { it.current() }
        val settled = scaleSettled && divider.value == targets.divider && current == targets.levels
        return if (settled) levelBarFrame(targets) else levelBarFrame(current, scale.value, divider.value)
    }
}

/**
 * Remembers the animated values of a bar and moves them towards [targets]. [levelIds] and the
 * Levels in [targets] are in declared order; values follow their Level's id when the order changes.
 */
@Composable
internal fun rememberLevelBarMotion(
    levelIds: List<String>,
    targets: LevelBarMotionTargets,
): LevelBarMotion {
    val scope = rememberCoroutineScope()
    val specs = LevelBarMotionSpecs(LocalAnimationScale.current)
    val currentSpecs by rememberUpdatedState(specs)
    val levels = levelIds.mapIndexed { index, id ->
        key(id) { remember { LevelBarLevelMotion(targets.levels[index]) } }
    }
    val scale = remember { LevelBarAnimatedValue(targets.scale) }
    val divider = remember { LevelBarAnimatedValue(targets.divider) }
    SideEffect {
        levels.forEachIndexed { index, level -> level.retarget(scope, targets.levels[index], specs) }
        scale.moveTo(scope, targets.scale, specs)
        // Starts together with a scale that is about to extend. One that shrinks keeps its divider
        // until the end value is back at the bar's end, which the effect below waits for.
        divider.fadeTo(scope, if (targets.scale > 1f || scale.value > 1f) 1f else 0f, specs)
    }
    LaunchedEffect(scale, divider) {
        snapshotFlow { scale.value > 1f }.collect { extended ->
            divider.fadeTo(this, if (extended) 1f else 0f, currentSpecs)
        }
    }
    return LevelBarMotion(levels, targets, scale, divider)
}

/** The measured sizes that decide where the start and end labels go, in pixels. */
internal data class LevelBarLabelSizes(
    val barWidth: Float,
    val startLabelWidth: Float,
    val endLabelWidth: Float,
    val hideBelow: Float,
    val showFrom: Float,
    val endInset: Float,
)

/** Fades the start label out while the end label is too close to it. */
@Stable
internal class LevelBarStartLabelMotion {
    private var sizes by mutableStateOf<LevelBarLabelSizes?>(null)
    private var fade: LevelBarAnimatedValue? = null
    private var shown = true

    /** Records the sizes of a measure pass. The first one decides how the label first appears. */
    fun onMeasured(newSizes: LevelBarLabelSizes, geometry: LevelBarGeometry) {
        if (fade == null) {
            shown = newSizes.placement(geometry.endFraction, geometry.extended).startLabelFits
            fade = LevelBarAnimatedValue(if (shown) 1f else 0f)
        }
        sizes = newSizes
    }

    /** The start label's opacity for the drawn [placement]. Read it only while placing. */
    fun opacity(placement: LevelBarLabelPlacement, hideBelow: Float): Float =
        levelBarStartLabelOpacity(fade?.value ?: 1f, placement.gap, hideBelow)

    /** Follows the drawn gap for as long as the row is composed. */
    suspend fun follow(motion: () -> LevelBarMotion, specs: () -> LevelBarMotionSpecs, scope: CoroutineScope) {
        snapshotFlow {
            sizes?.let { current ->
                val extended = motion().extended
                Triple(current, current.placement(motion().endFraction, extended).gap, extended)
            }
        }.filterNotNull().collect { (current, gap, extended) ->
            shown = levelBarStartLabelShown(shown, gap, current.hideBelow, current.showFrom, extended)
            fade?.fadeTo(scope, if (shown) 1f else 0f, specs())
        }
    }
}

/** Remembers the start label's fade and keeps it following [motion]. */
@Composable
internal fun rememberLevelBarStartLabelMotion(motion: LevelBarMotion): LevelBarStartLabelMotion {
    val startLabel = remember { LevelBarStartLabelMotion() }
    val currentMotion by rememberUpdatedState(motion)
    val currentSpecs by rememberUpdatedState(LevelBarMotionSpecs(LocalAnimationScale.current))
    LaunchedEffect(startLabel) {
        startLabel.follow(motion = { currentMotion }, specs = { currentSpecs }, scope = this)
    }
    return startLabel
}

/** Places both labels for an end value drawn at [endFraction] of the bar. */
internal fun LevelBarLabelSizes.placement(endFraction: Double, extended: Boolean): LevelBarLabelPlacement =
    levelBarLabelPlacement(
        barWidth = barWidth,
        endX = levelBarEndX(barWidth, endFraction, extended, endInset),
        startLabelWidth = startLabelWidth,
        endLabelWidth = endLabelWidth,
        minGap = hideBelow,
    )

/** How close to its target a position stops moving, as a fraction of the bar. */
private const val POSITION_THRESHOLD: Float = 0.0005f
