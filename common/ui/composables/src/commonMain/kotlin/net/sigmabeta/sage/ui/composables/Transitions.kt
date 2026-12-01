package net.sigmabeta.sage.ui.composables

import androidx.compose.animation.ContentTransform
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.VisibilityThreshold
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp

/*
 * Screen transitions: the slide-and-fade of a push or pop inside a tab, and the move between
 * top-level tabs. Each comes as a pure spec (plain numbers, from a direction and the animation
 * scale) and a builder that turns the spec into a `ContentTransform`, so the numbers can be tested
 * without a composition and the builder stays a thin translation.
 *
 * Every duration stretches by the animation scale, which a caller passes in (normally
 * `LocalAnimationScale.current`). The slide of a push or pop is a spring with no duration; its
 * period is proportional to `1 / sqrt(stiffness)`, so the stiffness is divided by the scale squared
 * to stretch it by the same factor and keep the slide and its fades finishing together.
 */

/** Which way a screen moves through the back stack. */
enum class ScreenDirection { PUSH, POP }

/** Which side an incoming tab slides in from. */
enum class TabSwitchDirection { FROM_START, FROM_END }

/** Authored stiffness of a push or pop slide at scale one. */
const val BASE_SLIDE_STIFFNESS: Float = Spring.StiffnessMediumLow

/** Authored duration of a tab switch at scale one. */
const val BASE_TAB_SWITCH_MILLIS: Int = 210

/** How far the outgoing tab travels downward, so on a tall screen it fades out rather than sliding its full height. */
val DEFAULT_TAB_SWITCH_MAX_SLIDE: Dp = 400.dp

/**
 * The smallest scale the slide spring is stretched by. A scale of zero means "no animation", and
 * dividing by it would hand the spring an infinite stiffness; this floor keeps it finite and makes
 * the slide settle within a frame or two instead.
 */
private const val MIN_SPRING_SCALE: Float = 0.01f

/** The numbers behind one push or pop, with the animation scale already applied. */
data class ScreenTransitionSpec(
    /** `true` when the incoming screen slides in from the start edge (a pop). */
    val enterFromStart: Boolean,
    val slideStiffness: Float,
    val fadeInMillis: Int,
    val fadeOutMillis: Int,
) {
    /** The incoming screen's horizontal offset at the start of the slide. */
    fun enterOffsetX(fullWidth: Int): Int = if (enterFromStart) -fullWidth else fullWidth

    /** The outgoing screen's horizontal offset at the end of the slide. */
    fun exitOffsetX(fullWidth: Int): Int = if (enterFromStart) fullWidth else -fullWidth
}

/**
 * The spec for a push or pop at [scale].
 *
 * A push enters from the end edge and the old screen leaves toward the start; a pop is the mirror.
 * A [scale] of zero or less finishes as fast as it can without dividing by zero.
 */
fun screenTransitionSpec(
    direction: ScreenDirection,
    scale: Float,
    baseFadeInMillis: Int = BASE_FADE_IN_MILLIS,
    baseFadeOutMillis: Int = BASE_FADE_OUT_MILLIS,
    baseStiffness: Float = BASE_SLIDE_STIFFNESS,
): ScreenTransitionSpec {
    val springScale = scale.coerceAtLeast(MIN_SPRING_SCALE)
    return ScreenTransitionSpec(
        enterFromStart = direction == ScreenDirection.POP,
        slideStiffness = baseStiffness / (springScale * springScale),
        fadeInMillis = scaledMillis(baseFadeInMillis, scale),
        fadeOutMillis = scaledMillis(baseFadeOutMillis, scale),
    )
}

/**
 * The push/pop transition: both screens slide horizontally on a spring while the incoming one
 * fades in and the outgoing one fades out.
 */
fun screenTransition(spec: ScreenTransitionSpec): ContentTransform {
    val slideSpec = spring<IntOffset>(
        stiffness = spec.slideStiffness,
        visibilityThreshold = IntOffset.VisibilityThreshold,
    )
    return (
        slideInHorizontally(slideSpec, spec::enterOffsetX) +
            fadeIn(tween(spec.fadeInMillis))
        ) togetherWith (
        slideOutHorizontally(slideSpec, spec::exitOffsetX) +
            fadeOut(tween(spec.fadeOutMillis))
        )
}

/** [screenTransition] for [direction] at [scale], with the authored bases. */
fun screenTransition(direction: ScreenDirection, scale: Float): ContentTransform =
    screenTransition(screenTransitionSpec(direction, scale))

/** The numbers behind one tab switch, with the animation scale already applied. */
data class TabSwitchSpec(
    val direction: TabSwitchDirection,
    val durationMillis: Int,
    val maxExitSlide: Dp,
) {
    /** The incoming tab's horizontal offset at the start of the slide. */
    fun enterOffsetX(fullWidth: Int): Int =
        if (direction == TabSwitchDirection.FROM_START) -fullWidth else fullWidth
}

/** The spec for a tab switch at [scale]. A [scale] of zero or less finishes in a millisecond. */
fun tabSwitchSpec(
    direction: TabSwitchDirection,
    scale: Float,
    baseMillis: Int = BASE_TAB_SWITCH_MILLIS,
    maxExitSlide: Dp = DEFAULT_TAB_SWITCH_MAX_SLIDE,
): TabSwitchSpec = TabSwitchSpec(
    direction = direction,
    durationMillis = scaledMillis(baseMillis, scale),
    maxExitSlide = maxExitSlide,
)

/**
 * Which side the incoming tab enters from.
 *
 * With [followIndexOrder] off it always enters from the start, as every tab switch always has. With
 * it on, moving to a later tab enters from the end and moving to an earlier (or the same) one from
 * the start, so the motion matches the tabs' left-to-right order.
 */
fun tabSwitchDirection(
    initialIndex: Int,
    targetIndex: Int,
    followIndexOrder: Boolean,
): TabSwitchDirection =
    if (followIndexOrder && targetIndex > initialIndex) {
        TabSwitchDirection.FROM_END
    } else {
        TabSwitchDirection.FROM_START
    }

/** The outgoing tab's downward travel: its full height, but no further than [maxSlidePx]. */
fun tabExitOffsetY(fullHeight: Int, maxSlidePx: Int): Int = minOf(fullHeight, maxSlidePx)

/**
 * The tab-switch transition: the incoming tab slides in horizontally while the outgoing one slides
 * down (up to the spec's cap) and fades out.
 */
fun tabSwitchTransition(spec: TabSwitchSpec, density: Density): ContentTransform {
    val maxSlidePx = with(density) { spec.maxExitSlide.roundToPx() }
    val enter = slideInHorizontally(
        animationSpec = tween(durationMillis = spec.durationMillis),
        initialOffsetX = spec::enterOffsetX,
    )
    val exit = slideOutVertically(
        animationSpec = tween(durationMillis = spec.durationMillis),
        targetOffsetY = { fullHeight -> tabExitOffsetY(fullHeight, maxSlidePx) },
    ) + fadeOut(animationSpec = tween(durationMillis = spec.durationMillis))
    return enter togetherWith exit
}
