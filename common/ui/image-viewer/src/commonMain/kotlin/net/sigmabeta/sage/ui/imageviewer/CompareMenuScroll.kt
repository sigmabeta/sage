package net.sigmabeta.sage.ui.imageviewer

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.LayoutCoordinates
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/**
 * The only thing that scrolls a picker's menu by key, and at once, so that the focused option is always whole.
 *
 * Compose's own scroll to what gets the focus can end early in a browser, a few pixels short: it gives up when a
 * step seems to have moved less than asked, which there can be down to rounding alone. [NoFocusScroll] turns it off.
 */
internal class CompareMenuScroll(
    private val state: ScrollState,
    private val margin: Float,
    private val scope: CoroutineScope,
) {
    /** All the options, as tall as they are together. */
    var content: LayoutCoordinates? = null
    private val options = mutableMapOf<Int, LayoutCoordinates>()

    fun place(index: Int, option: LayoutCoordinates) {
        options[index] = option
    }

    fun isPlaced(index: Int): Boolean = boundsOf(index) != null

    /** Scrolls the option to the top, as far as the menu goes. */
    fun showAtTop(index: Int) {
        boundsOf(index)?.let { scrollTo(it.top) }
    }

    /** Scrolls no further than it takes to show the whole option. */
    fun show(index: Int) {
        val bounds = boundsOf(index) ?: return
        when {
            bounds.top < state.value -> scrollTo(bounds.top)
            bounds.bottom > state.value + state.viewportSize -> scrollTo(bounds.bottom - state.viewportSize)
        }
    }

    private fun boundsOf(index: Int): Rect? {
        val parent = content?.takeIf { it.isAttached }
        val option = options[index]?.takeIf { it.isAttached }
        if (parent == null || option == null) return null
        val bounds = parent.localBoundingBoxOf(option, clipBounds = false)
        return Rect(bounds.left, bounds.top - margin, bounds.right, bounds.bottom + margin)
    }

    private fun scrollTo(y: Float) {
        scope.launch(start = CoroutineStart.UNDISPATCHED) {
            state.scrollTo(y.roundToInt().coerceIn(0, state.maxValue))
        }
    }
}

/** Never scrolls to what gets the focus. */
@OptIn(ExperimentalFoundationApi::class)
internal object NoFocusScroll : BringIntoViewSpec {
    override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float = 0f
}
