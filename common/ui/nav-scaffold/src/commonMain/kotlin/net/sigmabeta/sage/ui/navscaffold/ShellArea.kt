package net.sigmabeta.sage.ui.navscaffold

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.exclude
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import net.sigmabeta.sage.ui.composables.LocalAnimationScale
import net.sigmabeta.sage.ui.composables.scaledMillis
import net.sigmabeta.sage.ui.composables.steadyBarInsets
import net.sigmabeta.sage.ui.list.LocalListSideInsets
import kotlin.math.roundToInt

/** How large one scaffold's bars are when they are fully shown. */
@Stable
internal class ShellBarSizes {
    /** The rail's width, kept while it is gone. */
    var rail by mutableIntStateOf(0)

    /** What the inner `Scaffold` measured of its bars: zero for one that is gone. */
    var measured: PaddingValues by mutableStateOf(PaddingValues(0.dp))

    /** Whether the top bar is there to be measured. One that scrolling has collapsed is, at a height of zero. */
    var hasTopBar: () -> Boolean = { false }
    var hasBottomBar: () -> Boolean = { false }

    private var lastTop = 0
    private var lastBottom = 0

    /** The top bar's height, or what it last was: a screen that is leaving is still laid out below it. */
    fun top(density: Density): Int {
        val now = with(density) { measured.calculateTopPadding().roundToPx() }
        if (hasTopBar()) lastTop = now
        return lastTop
    }

    /** The bottom bar's height, or what it last was. */
    fun bottom(density: Density): Int {
        val now = measuredBottom(density)
        if (hasBottomBar()) lastBottom = now
        return lastBottom
    }

    /** What the inner `Scaffold` keeps free for the bottom bar now: nothing once that is gone. */
    fun measuredBottom(density: Density): Int = with(density) { measured.calculateBottomPadding().roundToPx() }
}

/**
 * What the bars of one [ShellChrome] take from each side of the window, as insets, while they slide in and out
 * too. [topShown] and [navShown] are how much of them shows, from 0 to 1.
 */
@Stable
internal class ShellArea(
    private val sizes: ShellBarSizes,
    val topShown: State<Float>,
    val navShown: State<Float>,
) : WindowInsets {
    private val rail: Int get() = (sizes.rail * navShown.value).roundToInt()

    override fun getLeft(density: Density, layoutDirection: LayoutDirection): Int =
        if (layoutDirection == LayoutDirection.Ltr) rail else 0

    override fun getRight(density: Density, layoutDirection: LayoutDirection): Int =
        if (layoutDirection == LayoutDirection.Rtl) rail else 0

    override fun getTop(density: Density): Int = (sizes.top(density) * topShown.value).roundToInt()

    override fun getBottom(density: Density): Int = (sizes.bottom(density) * navShown.value).roundToInt()

    /** How far down the bottom bar has slid from where the inner `Scaffold` puts it. Zero once it is gone. */
    fun bottomBarOffset(density: Density): Int =
        (sizes.measuredBottom(density) - getBottom(density)).coerceAtLeast(0)
}

/** As much of [insets] as [area]'s bars cover, except at the top, where a screen has never had to ask. */
private class CoveredInsets(private val area: ShellArea, private val insets: WindowInsets) : WindowInsets {
    override fun getLeft(density: Density, layoutDirection: LayoutDirection): Int =
        minOf(area.getLeft(density, layoutDirection), insets.getLeft(density, layoutDirection))

    override fun getRight(density: Density, layoutDirection: LayoutDirection): Int =
        minOf(area.getRight(density, layoutDirection), insets.getRight(density, layoutDirection))

    override fun getTop(density: Density): Int = 0

    override fun getBottom(density: Density): Int = minOf(area.getBottom(density), insets.getBottom(density))
}

/** The bars of the scaffold around this. Null outside a [SageNavScaffold]. */
internal val LocalShellBarSizes = compositionLocalOf<ShellBarSizes?> { null }

/** Where the bars of the scaffold around this are now, whichever screen's they are. */
internal val LocalShellBarsArea = compositionLocalOf<ShellArea?> { null }

private val LocalShellArea = compositionLocalOf<ShellArea?> { null }

private val LocalScreenIsLeaving = compositionLocalOf { false }

/**
 * The area of [chrome], following each change of it. When first composed it is at rest, or where [from] is now
 * and on its way to where [chrome] has it.
 */
@Composable
internal fun rememberShellArea(sizes: ShellBarSizes, chrome: ShellChrome, from: ShellArea? = null): ShellArea {
    val topShown = animateShown(chrome.showTopBar, from?.topShown)
    val navShown = animateShown(chrome.showNavBar, from?.navShown)
    return remember(sizes, topShown, navShown) { ShellArea(sizes, topShown, navShown) }
}

@Composable
private fun animateShown(shown: Boolean, from: State<Float>?): State<Float> {
    val target = if (shown) 1f else 0f
    val scale by rememberUpdatedState(LocalAnimationScale.current)
    val fraction = remember { Animatable(Snapshot.withoutReadObservation { from?.value } ?: target) }
    LaunchedEffect(fraction, target) {
        // At rest there is nothing to do, and an animation to where it is would still ask for frames.
        if (fraction.value != target) fraction.animateTo(target, barsSpec(shown, scale))
    }
    return remember(fraction) { fraction.asState() }
}

/** Android's own timing for its system bars, so that the app's bars move as one with them. */
internal fun barsSpec(shown: Boolean, scale: Float): AnimationSpec<Float> = if (scale <= 0f) {
    snap()
} else {
    tween(scaledMillis(if (shown) BARS_IN_MILLIS else BARS_OUT_MILLIS, scale), easing = FastOutSlowInEasing)
}

private const val BARS_IN_MILLIS = 275
private const val BARS_OUT_MILLIS = 340

/**
 * Lays [content] out beside and between the scaffold's bars, as [chrome] shows them. [SageNavScaffold] does it
 * for its whole content, unless that is told to lay out its screens itself.
 *
 * Such content, a navigation shell, calls this around each of its screens with that screen's own chrome. While
 * one screen replaces another, each then keeps the place its own bars leave it, and neither is resized as the
 * bars come and go. A change of a screen's own [chrome] moves its edges along with the bars.
 *
 * A screen that takes another's place without a transition shares what it shows with it, such as a list pane.
 * Call it with [startsAtBars], so that it starts where the bars are then, and goes along with them to where its
 * own [chrome] has them. Only the first composition uses it.
 *
 * Say when the screen [isLeaving], as another takes its place. It then keeps the place it has, whatever becomes of
 * its own [chrome] and the system's bars: what those do next is for the other screen.
 *
 * It provides the screen's [LocalListSideInsets] and consumes the insets that the bars cover. Outside a
 * [SageNavScaffold] it does nothing.
 */
@Composable
fun ShellScreenArea(
    chrome: ShellChrome,
    startsAtBars: Boolean = false,
    isLeaving: Boolean = false,
    content: @Composable () -> Unit,
) {
    val sizes = LocalShellBarSizes.current
    if (sizes == null) {
        content()
        return
    }
    val own = remember(isLeaving) { chrome }
    val area = rememberShellArea(
        sizes = sizes,
        chrome = if (isLeaving) own else chrome,
        from = LocalShellBarsArea.current.takeIf { startsAtBars },
    )
    val steady = steadyBarInsets()
    val sideInsets = remember(area, steady) { steady.only(WindowInsetsSides.Horizontal).exclude(area) }
    CompositionLocalProvider(
        LocalShellArea provides area,
        LocalListSideInsets provides sideInsets,
        LocalScreenIsLeaving provides isLeaving,
    ) {
        Box(Modifier.keepClearOf(area), propagateMinConstraints = true) { content() }
    }
}

/** Pads [area]'s bars, and consumes the insets they cover. */
@Composable
internal fun Modifier.keepClearOf(area: ShellArea): Modifier {
    val safe = WindowInsets.safeDrawing
    return this
        .padding(area.asPaddingValues())
        .consumeWindowInsets(remember(area, safe) { CoveredInsets(area, safe) })
}

/**
 * Pads what the system's bars cover of this beyond the shell's own bars, following them as they slide in and
 * out. For a viewer's page, which no bar may cover. What is inside reads what is left of the insets, such as
 * those of a cutout.
 *
 * Use it on something that fills its screen. In a screen that [ShellScreenArea] says is leaving, it pads what it
 * did before. Outside a [SageNavScaffold] it pads the system's bars.
 */
@Composable
fun Modifier.clearOfSystemBars(): Modifier {
    val system = heldInsets(WindowInsets.systemBars, LocalScreenIsLeaving.current)
    val area = LocalShellArea.current ?: return windowInsetsPadding(system)
    return this
        .padding(remember(area, system) { system.exclude(area) }.asPaddingValues())
        .consumeWindowInsets(remember(area, system) { system.union(area) })
}

/** [insets], or while [isHeld] what they were as it began. */
@Composable
private fun heldInsets(insets: WindowInsets, isHeld: Boolean): WindowInsets {
    val density = LocalDensity.current
    val direction = LocalLayoutDirection.current
    val held = remember(isHeld) {
        if (!isHeld) return@remember null
        Snapshot.withoutReadObservation {
            WindowInsets(
                left = insets.getLeft(density, direction),
                top = insets.getTop(density),
                right = insets.getRight(density, direction),
                bottom = insets.getBottom(density),
            )
        }
    }
    return held ?: insets
}
