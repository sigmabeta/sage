package net.sigmabeta.sage.ui.imageviewer

import androidx.compose.animation.core.AnimationState
import androidx.compose.animation.core.AnimationVector2D
import androidx.compose.animation.core.DecayAnimationSpec
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.animateDecay
import androidx.compose.animation.rememberSplineBasedDecay
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.geometry.Offset
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import net.sigmabeta.sage.appcomm.ActionSink
import net.sigmabeta.sage.appcomm.SageAction
import net.sigmabeta.sage.ui.composables.LocalAnimationScale
import net.sigmabeta.sage.ui.composables.prefersReducedMotion
import net.sigmabeta.sage.ui.composables.scaledMillis

/**
 * What moves the images while they are composed. [motionMillis] gives how long a motion takes that is so long at
 * animation scale one, and 0 when nothing should be animated.
 */
internal class ViewerDriver(
    val scope: CoroutineScope,
    val decay: DecayAnimationSpec<Offset>,
    val motionMillis: (baseMillis: Int) -> Int,
    val report: (SageAction) -> Unit,
)

/** The [ViewerDriver] of this place in the composition, which reports to the latest [actionSink]. */
@Composable
internal fun rememberViewerDriver(actionSink: ActionSink): ViewerDriver {
    val scope = rememberCoroutineScope()
    val decay = rememberSplineBasedDecay<Offset>()
    val animationScale = LocalAnimationScale.current
    val sink by rememberUpdatedState(actionSink)
    return remember(scope, decay, animationScale) {
        ViewerDriver(
            scope = scope,
            decay = decay,
            motionMillis = { base ->
                val isStill = animationScale <= 0f || prefersReducedMotion()
                if (isStill) 0 else scaledMillis(base, animationScale)
            },
            report = { sink.sendAction(it) },
        )
    }
}

/** One motion at a time: starting another stops the last. */
internal class ViewerMotion {
    private var job: Job? = null
    private var onStopped: () -> Unit = {}

    /** Runs [block] in [scope]. [onStopped] runs once, when it ends or is cut short. */
    fun start(scope: CoroutineScope, onStopped: () -> Unit = {}, block: suspend () -> Unit) {
        stop()
        this.onStopped = onStopped
        val started = scope.launch {
            block()
            end()
        }
        // It may have run to its end already.
        if (started.isActive) job = started
    }

    /** Stops it where it is, and returns whether anything moved. */
    fun stop(): Boolean {
        val running = job ?: return false
        running.cancel()
        end()
        return true
    }

    private fun end() {
        job = null
        onStopped.also { onStopped = {} }()
    }
}

/** Flings by [velocity] pixels per second through [panBy], which returns how far it went, until that is nowhere. */
internal suspend fun fling(decay: DecayAnimationSpec<Offset>, velocity: Offset, panBy: (Offset) -> Offset) {
    var last = Offset.Zero
    AnimationState(Offset.VectorConverter, last, AnimationVector2D(velocity.x, velocity.y)).animateDecay(decay) {
        val wanted = value - last
        last = value
        if (panBy(wanted) == Offset.Zero && wanted != Offset.Zero) cancelAnimation()
    }
}

/**
 * The index of the item that [isCurrent], or when the list no longer has it, of the nearest to where it last was;
 * -1 in an empty list.
 */
internal inline fun <T> List<T>.currentIndex(lastIndex: Int, isCurrent: (T) -> Boolean): Int {
    val index = indexOfFirst(isCurrent)
    return if (index >= 0) index else lastIndex.coerceAtMost(this.lastIndex)
}
