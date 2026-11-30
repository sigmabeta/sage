@file:Suppress("MagicNumber")

package net.sigmabeta.sage.ui.composables.utils

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.offset

private val MIN_INNER_PADDING = 8.dp

/** Rounded shape clipped around a clickable list row so its focus/press highlight is rounded. */
val FocusAreaShape = RoundedCornerShape(8.dp)

/**
 * Whether a row may draw its focus area past its own bounds (see [outerFocusPadding]). A container
 * that clips its rows and has no margin for the highlight to grow into turns this off.
 */
internal val LocalFocusAreaOutset = staticCompositionLocalOf { true }

/**
 * Half the supplied horizontal padding plus the full vertical padding, applied OUTSIDE a row's
 * focus area so the highlight is inset from the screen edge. Pair with [innerFocusPadding].
 *
 * When [padding] is too small to cover the inner floor (e.g. the grid render path hands items an
 * empty [PaddingValues]), the focus area grows outward by the difference, into the container's own
 * margin, so the content still starts where [padding] says it should.
 */
@Composable
fun Modifier.outerFocusPadding(
    padding: PaddingValues,
    omitStart: Boolean = false,
    omitEnd: Boolean = false,
): Modifier {
    val layoutDirection = LocalLayoutDirection.current
    val outer = PaddingValues(
        start = padding.calculateStartPadding(layoutDirection) / 2,
        top = padding.calculateTopPadding(),
        end = padding.calculateEndPadding(layoutDirection) / 2,
        bottom = padding.calculateBottomPadding(),
    )
    if (!LocalFocusAreaOutset.current) return padding(outer)

    val shortfall = padding.focusAreaShortfall()
    return padding(outer).focusAreaOutset(
        start = if (omitStart) 0.dp else shortfall,
        end = if (omitEnd) 0.dp else shortfall,
    )
}

/** The same growth as [outerFocusPadding]'s, for a card that holds its rows' focus areas. */
@Composable
internal fun Modifier.focusCardOutset(padding: PaddingValues): Modifier {
    val shortfall = padding.focusAreaShortfall()
    return focusAreaOutset(start = shortfall, end = shortfall)
}

/** How far short of the inner floor this padding's inner half falls. */
@Composable
private fun PaddingValues.focusAreaShortfall(): Dp =
    (MIN_INNER_PADDING - calculateEndPadding(LocalLayoutDirection.current) / 2).coerceAtLeast(0.dp)

/** Measures and draws the content wider than the space it reports, by [start] and [end]. */
private fun Modifier.focusAreaOutset(start: Dp, end: Dp): Modifier =
    if (start == 0.dp && end == 0.dp) {
        this
    } else {
        layout { measurable, constraints ->
            val startPx = start.roundToPx()
            val extra = startPx + end.roundToPx()
            val placeable = measurable.measure(constraints.offset(horizontal = extra))
            layout((placeable.width - extra).coerceAtLeast(0), placeable.height) {
                placeable.placeRelative(-startPx, 0)
            }
        }
    }

/**
 * The other half of the horizontal padding, applied INSIDE the focus area and floored at
 * [MIN_INNER_PADDING] so content keeps breathing room inside the highlight even when the caller
 * supplies little or no horizontal padding. Pair with [outerFocusPadding].
 */
@Composable
fun PaddingValues.innerFocusPadding(
    omitStart: Boolean = false,
    omitEnd: Boolean = false,
): PaddingValues = PaddingValues(
        start = unlessOmitted(omitStart),
        end = unlessOmitted(omitEnd),
    )

@Composable
private fun PaddingValues.unlessOmitted(
    omit: Boolean,
): Dp = if (omit) {
    0.dp
} else {
    val layoutDirection = LocalLayoutDirection.current
    (calculateEndPadding(layoutDirection) / 2).coerceAtLeast(MIN_INNER_PADDING)
}
