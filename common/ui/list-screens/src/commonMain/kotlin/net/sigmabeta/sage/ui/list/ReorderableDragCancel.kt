package net.sigmabeta.sage.ui.list

import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEvent
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.PointerInputModifierNode
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.util.fastAny

/**
 * Tells a cancelled drag from a finished one. The reorderable library reports both with the same
 * `onDragStopped`, so [observeDragCancel] looks at each event just before the library does.
 */
internal class ReorderableDragCancel {
    /** Whether the event being delivered takes the pointer away from the drag instead of releasing it. */
    var isCancelled = false
}

/**
 * Keeps [observer] up to date. Goes after the library's drag handle in the modifier chain: the inner
 * modifier gets the main pass, and a cancel, before the outer one.
 */
internal fun Modifier.observeDragCancel(observer: ReorderableDragCancel): Modifier =
    this then DragCancelElement(observer)

private data class DragCancelElement(private val observer: ReorderableDragCancel) : ModifierNodeElement<DragCancelNode>() {
    override fun create() = DragCancelNode(observer)

    override fun update(node: DragCancelNode) {
        node.observer = observer
    }

    override fun InspectorInfo.inspectableProperties() {
        name = "observeDragCancel"
    }
}

private class DragCancelNode(var observer: ReorderableDragCancel) :
    Modifier.Node(),
    PointerInputModifierNode {

    override fun onPointerEvent(pointerEvent: PointerEvent, pass: PointerEventPass, bounds: IntSize) {
        // Consumed before the drag handle got it: another gesture took the pointer.
        if (pass == PointerEventPass.Main) observer.isCancelled = pointerEvent.changes.fastAny { it.isConsumed }
    }

    override fun onCancelPointerInput() {
        observer.isCancelled = true
    }

    /**
     * A handle that leaves the list, scrolled out of view for example, also gets a cancel, but the row
     * stays where it was dragged to. This node is detached before the library's, which ends the drag.
     */
    override fun onDetach() {
        observer.isCancelled = false
    }
}
