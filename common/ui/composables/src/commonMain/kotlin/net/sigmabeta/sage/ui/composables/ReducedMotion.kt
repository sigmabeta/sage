package net.sigmabeta.sage.ui.composables

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.MotionDurationScale

/**
 * Whether the reader asked the browser for less motion (`prefers-reduced-motion`). False on Android and the desktop:
 * Android's setting already scales every Compose animation.
 *
 * In a composition prefer [isMotionReduced], which knows the other ways to ask.
 */
expect fun prefersReducedMotion(): Boolean

/**
 * Whether content should do without motion: the app's [LocalAnimationScale] is 0, the system's animations are off, or
 * the browser [prefersReducedMotion].
 *
 * An animation that ends is over at once in the first two cases anyway. Ask this to replace one that never ends, such
 * as a progress ring, or to leave an animation out instead of running it very fast.
 */
@Composable
fun isMotionReduced(): Boolean {
    val systemScale = rememberCoroutineScope().coroutineContext[MotionDurationScale]?.scaleFactor ?: 1f
    return systemScale <= 0f || isAnimationOff()
}

/** [isMotionReduced] without the system's own scale, which Compose applies itself. Cheap enough for every row. */
@Composable
internal fun isAnimationOff(): Boolean {
    val browserAsks = remember { prefersReducedMotion() }
    return browserAsks || LocalAnimationScale.current <= 0f
}
