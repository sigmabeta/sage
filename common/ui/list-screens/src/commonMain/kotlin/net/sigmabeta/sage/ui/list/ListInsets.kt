package net.sigmabeta.sage.ui.list

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Extra bottom inset that scrollable list/grid content should reserve, beyond the system
 * navigation bar inset — e.g. for a floating mini-player or other persistent bottom UI.
 *
 * Apps provide a value (typically an animated [androidx.compose.ui.unit.Dp]) near their
 * scaffold; [ListScreen] and [GridScreen] add it to their `contentPadding.bottom` so the
 * user can scroll the last items above whatever is floating below. Defaults to `0.dp`.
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

/** The content padding shared by every list screen: [sideMargin] plus the insets declared above. */
@Composable
internal fun listContentPadding(sideMargin: Dp = 0.dp): PaddingValues {
    val sideInsets = LocalListSideInsets.current.asPaddingValues()
    val layoutDirection = LocalLayoutDirection.current
    val navigationBar = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()

    return PaddingValues(
        start = sideMargin + sideInsets.calculateStartPadding(layoutDirection),
        top = VERTICAL_MARGIN,
        end = sideMargin + sideInsets.calculateEndPadding(layoutDirection),
        bottom = VERTICAL_MARGIN + navigationBar + LocalListBottomInset.current,
    )
}

private val VERTICAL_MARGIN = 16.dp
