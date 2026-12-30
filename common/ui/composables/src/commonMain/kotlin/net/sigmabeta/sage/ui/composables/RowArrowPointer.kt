package net.sigmabeta.sage.ui.composables

import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEvent
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.isPrimaryPressed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection

/** Where the two row arrow circles are in a row of [rowSize]: the one hit test for hover, hold and clicks. */
internal class RowArrowGeometry(
    private val rowSize: IntSize,
    private val layoutDirection: LayoutDirection,
    density: Density,
) {
    /** The circle's diameter: [ROW_ARROW_SIZE], or the row's height when that is less. */
    val buttonSize: Dp = with(density) {
        if (rowSize.height > 0) minOf(ROW_ARROW_SIZE, rowSize.height.toDp()) else ROW_ARROW_SIZE
    }

    private val radius = with(density) { buttonSize.toPx() } / 2f
    private val inset = with(density) { ROW_ARROW_INSET.toPx() }

    fun topLeft(direction: RowArrowDirection): Offset = center(direction) - Offset(radius, radius)

    /** The button whose circle contains [position], shown or not. */
    fun buttonAt(position: Offset): RowArrowDirection? = RowArrowDirection.entries.firstOrNull { direction ->
        (position - center(direction)).getDistanceSquared() <= radius * radius
    }

    private fun center(direction: RowArrowDirection): Offset {
        val onLeft = (direction == RowArrowDirection.Previous) == (layoutDirection == LayoutDirection.Ltr)
        val fromEdge = inset + radius
        return Offset(if (onLeft) fromEdge else rowSize.width - fromEdge, rowSize.height / 2f)
    }
}

/** Where the mouse is over a sideways row. Touch and pen contact counts as the mouse having left. */
@Stable
internal class RowArrowMouse {
    var overRow by mutableStateOf(false)
        private set

    private var position by mutableStateOf(Offset.Zero)

    fun buttonIn(geometry: RowArrowGeometry): RowArrowDirection? =
        if (overRow) geometry.buttonAt(position) else null

    /**
     * Only an enter or a move brings the mouse over the row. A held mouse button keeps sending moves from
     * outside the row, so the position decides.
     */
    fun track(event: PointerEvent, rowSize: IntSize) {
        event.mouseChange?.let { mouse ->
            position = mouse.position
            val inside = mouse.position.x >= 0f && mouse.position.x < rowSize.width &&
                mouse.position.y >= 0f && mouse.position.y < rowSize.height
            overRow = when (event.type) {
                PointerEventType.Enter, PointerEventType.Move -> inside
                PointerEventType.Exit -> false
                else -> overRow && inside
            }
        }
        if (event.changes.any { it.type != PointerType.Mouse && it.pressed }) overRow = false
    }
}

/** What the row's pointer input needs to know about the button on one side. */
internal interface RowArrowTarget {
    /** Whether a click steps the row. */
    val enabled: Boolean

    /** Whether the button keeps clicks from the card under it. */
    val takesClicks: Boolean
    val interactionSource: MutableInteractionSource
}

/**
 * Watches the mouse over a sideways row and clicks its arrow buttons.
 *
 * The buttons are drawn over the row and have no pointer input of their own: an input node there would
 * keep touch, pen and the sideways wheel from the row beneath. The row's parent watches the initial pass
 * instead and consumes only a primary mouse press inside a circle whose button takes clicks, and that
 * press's release, so the card under it sees neither. Every other event passes untouched.
 */
internal fun Modifier.rowArrowPointer(
    mouse: RowArrowMouse,
    geometry: () -> RowArrowGeometry,
    target: (RowArrowDirection) -> RowArrowTarget,
    onClick: (RowArrowDirection) -> Unit,
): Modifier = pointerInput(mouse) {
    val clicks = RowArrowClicks(mouse, geometry, target, onClick)
    awaitPointerEventScope {
        try {
            while (true) {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                mouse.track(event, size)
                clicks.handle(event)
            }
        } finally {
            clicks.cancel()
        }
    }
}

private class RowArrowClicks(
    private val mouse: RowArrowMouse,
    private val geometry: () -> RowArrowGeometry,
    private val target: (RowArrowDirection) -> RowArrowTarget,
    private val onClick: (RowArrowDirection) -> Unit,
) {
    /** A press taken from the row. [interaction] goes once it can no longer click. */
    private class Press(
        val direction: RowArrowDirection,
        val source: MutableInteractionSource,
        var interaction: PressInteraction.Press?,
    )

    private var primaryDown = false
    private var press: Press? = null

    fun handle(event: PointerEvent) {
        val change = event.mouseChange ?: return
        val wasDown = primaryDown
        primaryDown = change.pressed && event.buttons.isPrimaryPressed
        if (press != null && mouse.buttonIn(geometry()) != press?.direction) cancel()
        if (event.type == PointerEventType.Press && primaryDown && !wasDown) {
            begin(change)
        } else if (wasDown && !primaryDown) {
            // Any other event with the button up means the release was missed.
            if (event.type == PointerEventType.Release) end(change) else cancel()
            press = null
        }
    }

    /** The press can no longer click, but its release still belongs to it. */
    fun cancel() {
        val current = press ?: return
        current.interaction?.let { current.source.tryEmit(PressInteraction.Cancel(it)) }
        current.interaction = null
    }

    private fun begin(change: PointerInputChange) {
        // A parent has taken the press, as a screen that is leaving does.
        val direction = (if (change.isConsumed) null else mouse.buttonIn(geometry())) ?: return
        val button = target(direction)
        if (!button.takesClicks) return
        change.consume()
        val interaction = if (button.enabled) {
            PressInteraction.Press(change.position - geometry().topLeft(direction))
        } else {
            null
        }
        interaction?.let { button.interactionSource.tryEmit(it) }
        press = Press(direction, button.interactionSource, interaction)
    }

    private fun end(change: PointerInputChange) {
        val current = press ?: return
        // A gesture cancelled by the system ends with a release that is already consumed.
        if (change.isConsumed) cancel()
        change.consume()
        val interaction = current.interaction ?: return
        current.source.tryEmit(PressInteraction.Release(interaction))
        if (target(current.direction).enabled) onClick(current.direction)
    }
}

private val PointerEvent.mouseChange: PointerInputChange?
    get() = changes.firstOrNull { it.type == PointerType.Mouse }
