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
import androidx.compose.ui.node.requireLayoutCoordinates
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.relocation.BringIntoViewModifierNode
import androidx.compose.ui.relocation.bringIntoView
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.util.fastAny
import androidx.compose.ui.util.fastFilter

/**
 * Keeps the lists around a row still when the row, or a button in it, is pressed. Compose gives what is
 * pressed the focus, and would then scroll it into view if an edge cuts it off.
 *
 * Only the press's own request is held back. Focus from a key, a program or a screen reader still scrolls,
 * also right after a press, and so does a pressed text field. [animatedRowModifier] includes this; a lazy
 * list whose rows don't use that puts this on each row, outside its `clickable`.
 */
fun Modifier.staysWhenPressed(): Modifier = this then PressedRowElement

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
private class PressedRowNode :
    Modifier.Node(),
    PointerInputModifierNode,
    BringIntoViewModifierNode {
    /** The presses being dispatched to the row right now. */
    private var presses: List<PointerInputChange> = emptyList()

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

    override suspend fun bringIntoView(childCoordinates: LayoutCoordinates, boundsProvider: () -> Rect?) {
        if (presses.fastAny { it.isConsumed }) return
        bringIntoView {
            boundsProvider()?.takeIf { isAttached && childCoordinates.isAttached }?.let { bounds ->
                bounds.translate(requireLayoutCoordinates().localPositionOf(childCoordinates, Offset.Zero))
            }
        }
    }
}
