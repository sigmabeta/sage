package net.sigmabeta.sage.ui.list

import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.Dp
import net.sigmabeta.sage.list.WidthClass
import kotlin.math.roundToInt

/** The class for [widthDp], with the same breakpoints as [WidthClass.fromDp]. */
fun WidthClass.Companion.fromDp(widthDp: Dp): WidthClass = fromDp(widthDp.value)

/**
 * The width class of the current window, with its width rounded to a whole dp first.
 *
 * Optional: an app that measures something else (the width of its content area, say) calls
 * [WidthClass.fromDp] with that and passes the result on.
 */
@Composable
fun currentWindowWidthClass(): WidthClass {
    val widthPx = LocalWindowInfo.current.containerSize.width
    val density = LocalDensity.current
    val widthDp = with(density) { widthPx.toDp() }.value.roundToInt()
    return WidthClass.fromDp(widthDp)
}
