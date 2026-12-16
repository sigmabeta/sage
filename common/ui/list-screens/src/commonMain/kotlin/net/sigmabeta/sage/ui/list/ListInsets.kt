package net.sigmabeta.sage.ui.list

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.exclude
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.onConsumedWindowInsetsChanged
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Height of a floating bottom overlay (for example a mini-player) that scrollable list/grid
 * content should reserve. This is the overlay's own height only, never the system navigation
 * bar or the keyboard: the list screens add those separately through their consumed-insets
 * navigation-bar helper.
 *
 * `SageNavScaffold` provides it: while its bottom overlay is shown it measures the overlay
 * content and animates the value between that height and `0.dp`. [ListScreen], [GridScreen],
 * [ReorderableScreen] and `SearchScreen` add it to their `contentPadding.bottom` so the user
 * can scroll the last items above the overlay. Defaults to `0.dp`.
 */
val LocalListBottomInset = compositionLocalOf { 0.dp }

/**
 * Left/right window insets — side display cutouts and a landscape 3-button navigation bar — that
 * scrollable list/grid content must stay clear of. [ListScreen], [GridScreen] and
 * [ReorderableScreen] add its horizontal sides to their `contentPadding`; vertical sides are ignored.
 *
 * Apps provide it near their scaffold, which is the only place that knows what already covers an
 * edge: usually `WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal)`, narrowed to
 * [androidx.compose.foundation.layout.WindowInsetsSides.End] while a navigation rail occupies the
 * start edge. Defaults to no insets.
 */
val LocalListSideInsets = compositionLocalOf { WindowInsets(0, 0, 0, 0) }

/**
 * Tracks the window insets consumed by ancestors of a scrolling list or grid.
 *
 * Attach [modifier] to the list/grid (or a parent) so [insets] follows what ancestor
 * `windowInsetsPadding` and `consumeWindowInsets` modifiers have already applied. The bottom
 * navigation-bar padding then reads [navigationBarBottomInset], so a scaffold that already covers
 * that edge (a bottom bar, or the IME padding above the keyboard) does not get the system navigation
 * bar counted twice. When nothing is consumed, the helper returns the full navigation-bar inset.
 *
 * Consumed insets are reported after layout, so the first layout uses the full navigation-bar
 * inset and the padding shrinks once the consumed insets arrive, as with Material's `Scaffold`.
 */
@Stable
class ConsumedWindowInsetsState internal constructor(initial: WindowInsets) {
    /** The window insets already consumed by ancestors. */
    var insets: WindowInsets by mutableStateOf(initial)
        private set

    /** Attach to the scrolling list/grid or a parent so [insets] tracks its ancestors. */
    val modifier: Modifier = Modifier.onConsumedWindowInsetsChanged { insets = it }
}

/** Remembers a [ConsumedWindowInsetsState] for the current composition. */
@Composable
fun rememberConsumedWindowInsets(): ConsumedWindowInsetsState =
    remember { ConsumedWindowInsetsState(WindowInsets(0, 0, 0, 0)) }

/**
 * The system navigation-bar bottom inset, net of the insets already [consumed] by ancestors, in dp.
 * Zero when an ancestor has already covered the bottom edge.
 */
@Composable
fun navigationBarBottomInset(consumed: WindowInsets): Dp {
    val density = LocalDensity.current
    return navigationBarBottomInset(
        navigationBars = WindowInsets.navigationBars,
        consumed = consumed,
        density = density,
    )
}

internal fun navigationBarBottomInset(
    navigationBars: WindowInsets,
    consumed: WindowInsets,
    density: Density,
): Dp = with(density) {
    navigationBars
        .only(WindowInsetsSides.Bottom)
        .exclude(consumed)
        .getBottom(this)
        .toDp()
}

/** The content padding shared by every list screen: [sideMargin] plus the insets declared above. */
@Composable
internal fun listContentPadding(
    sideMargin: Dp = 0.dp,
    consumedWindowInsets: WindowInsets = WindowInsets(0, 0, 0, 0),
): PaddingValues {
    val sideInsets = LocalListSideInsets.current.asPaddingValues()
    val layoutDirection = LocalLayoutDirection.current
    val navigationBar = navigationBarBottomInset(consumedWindowInsets)

    return PaddingValues(
        start = sideMargin + sideInsets.calculateStartPadding(layoutDirection),
        top = VERTICAL_MARGIN,
        end = sideMargin + sideInsets.calculateEndPadding(layoutDirection),
        bottom = VERTICAL_MARGIN + navigationBar + LocalListBottomInset.current,
    )
}

private val VERTICAL_MARGIN = 16.dp
