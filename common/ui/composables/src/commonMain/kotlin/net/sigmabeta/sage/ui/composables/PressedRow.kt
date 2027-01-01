package net.sigmabeta.sage.ui.composables

import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.pointer.PointerEvent
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.changedToDownIgnoreConsumed
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.PointerInputModifierNode
import androidx.compose.ui.node.TraversableNode
import androidx.compose.ui.node.findNearestAncestor
import androidx.compose.ui.node.requireLayoutCoordinates
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.relocation.BringIntoViewModifierNode
import androidx.compose.ui.relocation.bringIntoView
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.util.fastAny
import androidx.compose.ui.util.fastFilter

/**
 * Goes on a lazy list, grid or row whose items use [staysWhenPressed] or [animatedRowModifier]: it tells
 * them when a press is under way. The items can't watch for themselves: an item that takes pointer input
 * also takes the touches that land in the extended touch area of a low item beside it.
 *
 * One on the outermost list is enough for everything in it. A row with a scroller of its own needs another
 * [staysWhenPressed] inside that scroller, as described there.
 */
fun Modifier.watchPresses(): Modifier = this then PressWatchElement

/**
 * Keeps the lists around a row still when the row, or a button in it, is pressed. Compose gives what is
 * pressed the focus, and would then scroll it into view if an edge cuts it off.
 *
 * Only the press's own request is held back. Focus from a key, a program or a screen reader still scrolls,
 * also right after a press, and so does a pressed text field.
 *
 * [animatedRowModifier] includes this; a lazy list whose rows don't use that puts this on each row, outside
 * its `clickable`. Either way the list, or one around it, needs [watchPresses].
 *
 * A row whose content scrolls by itself needs this inside that scroller too. Every scroller passes the
 * request on to the list later, when the press can no longer be told from a key, so it must not get that far:
 *
 * ```kotlin
 * Row(modifier.horizontalScroll(rememberScrollState()).staysWhenPressed()) { chips.forEach { Chip(it) } }
 * ```
 *
 * In a `LazyRow` or a pager it goes on each item or page. [HorizontalScroller] has it on its items.
 */
fun Modifier.staysWhenPressed(): Modifier = this then PressedRowElement

private data object PressWatchElement : ModifierNodeElement<PressWatchNode>() {
    override fun create() = PressWatchNode()

    override fun update(node: PressWatchNode) = Unit

    override fun InspectorInfo.inspectableProperties() {
        name = "watchPresses"
    }
}

private data object PressedRowElement : ModifierNodeElement<PressedRowNode>() {
    override fun create() = PressedRowNode()

    override fun update(node: PressedRowNode) = Unit

    override fun InspectorInfo.inspectableProperties() {
        name = "staysWhenPressed"
    }
}

/**
 * A `clickable` consumes the press, takes the focus and asks to be brought into view in one go, while the
 * press is being dispatched. So its request is the one that arrives after this node saw the press on the way
 * in, before it sees it on the way out, and with the press consumed. A text field asks before it consumes
 * the press (mouse) or when the press is let go (touch).
 */
private class PressWatchNode :
    Modifier.Node(),
    PointerInputModifierNode,
    TraversableNode {
    override val traverseKey: Any = PressWatchElement

    /** The presses being dispatched right now. */
    private var presses: List<PointerInputChange> = emptyList()

    /** True while a `clickable` in here handles the press that it was just given. */
    val isPressTaken: Boolean
        get() = presses.fastAny { it.isConsumed }

    override fun onPointerEvent(pointerEvent: PointerEvent, pass: PointerEventPass, bounds: IntSize) {
        presses = if (pass == PointerEventPass.Initial) {
            pointerEvent.changes.fastFilter { it.changedToDownIgnoreConsumed() }
        } else {
            emptyList()
        }
    }

    override fun onCancelPointerInput() {
        presses = emptyList()
    }

    override fun onDetach() {
        presses = emptyList()
    }
}

private class PressedRowNode :
    Modifier.Node(),
    BringIntoViewModifierNode {
    override suspend fun bringIntoView(childCoordinates: LayoutCoordinates, boundsProvider: () -> Rect?) {
        val watch = findNearestAncestor(PressWatchElement) as? PressWatchNode
        if (watch?.isPressTaken == true) return
        bringIntoView {
            boundsProvider()?.takeIf { isAttached && childCoordinates.isAttached }?.let { bounds ->
                bounds.translate(requireLayoutCoordinates().localPositionOf(childCoordinates, Offset.Zero))
            }
        }
    }
}
