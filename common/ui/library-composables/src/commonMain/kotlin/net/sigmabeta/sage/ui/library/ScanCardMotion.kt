package net.sigmabeta.sage.ui.library

import androidx.compose.animation.ContentTransform
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import net.sigmabeta.sage.ui.composables.BASE_FADE_IN_MILLIS
import net.sigmabeta.sage.ui.composables.BASE_FADE_OUT_MILLIS
import net.sigmabeta.sage.ui.composables.LocalAnimationScale
import net.sigmabeta.sage.ui.composables.isMotionReduced
import net.sigmabeta.sage.ui.composables.scaledMillis

/** How the scan card moves: SAGE's fades at the app's animation scale, or nothing at all when [isReduced]. */
@Immutable
internal data class ScanCardMotion(val isReduced: Boolean, private val scale: Float) {
    private val inMillis get() = scaledMillis(BASE_FADE_IN_MILLIS, scale)
    private val outMillis get() = scaledMillis(BASE_FADE_OUT_MILLIS, scale)

    /** For a color or a size that changes in place. */
    fun <T> change(): FiniteAnimationSpec<T> = if (isReduced) snap() else tween(inMillis)

    fun fadeIn(): EnterTransition = if (isReduced) EnterTransition.None else fadeIn(tween(inMillis))

    fun fadeOut(): ExitTransition = if (isReduced) ExitTransition.None else fadeOut(tween(outMillis))

    /** One content gives way to another, and the space they take changes with them. */
    fun crossfade(): ContentTransform = ContentTransform(
        targetContentEnter = fadeIn(),
        initialContentExit = fadeOut(),
        sizeTransform = if (isReduced) null else SizeTransform(clip = false) { _, _ -> tween(inMillis) },
    )

    fun grow(): EnterTransition =
        if (isReduced) EnterTransition.None else expandVertically(tween(inMillis), Alignment.Top) + fadeIn()

    fun shrink(): ExitTransition =
        if (isReduced) ExitTransition.None else shrinkVertically(tween(outMillis), Alignment.Top) + fadeOut()
}

@Composable
internal fun rememberScanCardMotion(): ScanCardMotion {
    val isReduced = isMotionReduced()
    val scale = LocalAnimationScale.current
    return remember(isReduced, scale) { ScanCardMotion(isReduced, scale) }
}
