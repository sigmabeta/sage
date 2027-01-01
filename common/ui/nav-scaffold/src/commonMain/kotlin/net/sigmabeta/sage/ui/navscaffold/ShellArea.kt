package net.sigmabeta.sage.ui.navscaffold

import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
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
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.layout.MeasureScope
import androidx.compose.ui.node.CompositionLocalConsumerModifierNode
import androidx.compose.ui.node.LayoutModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.currentValueOf
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.constrainHeight
import androidx.compose.ui.unit.constrainWidth
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.offset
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

    fun bottom(density: Density): Int {
        val now = with(density) { measured.calculateBottomPadding().roundToPx() }
        if (hasBottomBar()) lastBottom = now
        return lastBottom
    }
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

    /** How far down the bottom bar has slid. */
    fun bottomBarOffset(density: Density): Int = sizes.bottom(density) - getBottom(density)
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

private val LocalShellArea = compositionLocalOf<ShellArea?> { null }

/** The area of [chrome]: at rest when first composed, then following each change of [chrome]. */
@Composable
internal fun rememberShellArea(sizes: ShellBarSizes, chrome: ShellChrome): ShellArea {
    val topShown = animateShown(chrome.showTopBar, "ShellArea.top")
    val navShown = animateShown(chrome.showNavBar, "ShellArea.nav")
    return remember(sizes, topShown, navShown) { ShellArea(sizes, topShown, navShown) }
}

@Composable
private fun animateShown(shown: Boolean, label: String): State<Float> = animateFloatAsState(
    targetValue = if (shown) 1f else 0f,
    animationSpec = barsSpec(shown, LocalAnimationScale.current),
    label = label,
)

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
 * It provides the screen's [LocalListSideInsets] and consumes the insets that the bars cover. Outside a
 * [SageNavScaffold] it does nothing.
 */
@Composable
fun ShellScreenArea(chrome: ShellChrome, content: @Composable () -> Unit) {
    val sizes = LocalShellBarSizes.current
    if (sizes == null) {
        content()
        return
    }
    val area = rememberShellArea(sizes, chrome)
    val steady = steadyBarInsets()
    val sideInsets = remember(area, steady) { steady.only(WindowInsetsSides.Horizontal).exclude(area) }
    CompositionLocalProvider(
        LocalShellArea provides area,
        LocalListSideInsets provides sideInsets,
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
 * What the shell's bars take from each side of the screen calling this, as its [ShellScreenArea] pads them: for
 * something inside [underShellBars] content that must stay clear of them. They move with the bars. Zero outside
 * a [SageNavScaffold].
 */
@Composable
fun shellBarInsets(): WindowInsets = LocalShellArea.current ?: NoInsets

private val NoInsets = WindowInsets(0, 0, 0, 0)

/**
 * Lays this out over the whole window, under the shell's bars, which then slide over it: it stays where it is
 * and keeps its size while they come and go. For a viewer's page. What must stay clear of the bars belongs
 * beside it, without this modifier.
 *
 * Use it on something that fills its screen, with no padding or clipping between the two. The parent still
 * sees the size between the bars. Outside a [SageNavScaffold] it does nothing.
 */
fun Modifier.underShellBars(): Modifier = this then UnderShellBarsElement

private data object UnderShellBarsElement : ModifierNodeElement<UnderShellBarsNode>() {
    override fun create() = UnderShellBarsNode()

    override fun update(node: UnderShellBarsNode) = Unit
}

private class UnderShellBarsNode :
    Modifier.Node(),
    LayoutModifierNode,
    CompositionLocalConsumerModifierNode {
    override fun MeasureScope.measure(measurable: Measurable, constraints: Constraints): MeasureResult {
        val area = currentValueOf(LocalShellArea)
        val left = area?.getLeft(this, layoutDirection) ?: 0
        val top = area?.getTop(this) ?: 0
        val horizontal = left + (area?.getRight(this, layoutDirection) ?: 0)
        val vertical = top + (area?.getBottom(this) ?: 0)

        val placeable = measurable.measure(constraints.offset(horizontal, vertical))
        return layout(
            constraints.constrainWidth(placeable.width - horizontal),
            constraints.constrainHeight(placeable.height - vertical),
        ) { placeable.place(-left, -top) }
    }
}
