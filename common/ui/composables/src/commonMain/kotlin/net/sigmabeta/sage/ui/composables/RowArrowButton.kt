package net.sigmabeta.sage.ui.composables

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.HoverInteraction
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.paint
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.awaitCancellation
import net.sigmabeta.sage.ui.Icon as SageIcon
import net.sigmabeta.sage.ui.vector

/** Layout constants shared by the row arrows and the distance rule. */
internal val ROW_ARROW_SIZE: Dp = 40.dp
internal val ROW_ARROW_INSET: Dp = 8.dp
internal val ROW_ARROW_GAP: Dp = 8.dp
internal val ROW_ARROW_CLEAR_INSET: Dp = ROW_ARROW_INSET + ROW_ARROW_SIZE + ROW_ARROW_GAP

/**
 * Transparent margin around the button so its fade layer is larger than the 40 dp circle and does
 * not clip the shadow. The circle stays at the centre of the wrapper.
 */
internal val ROW_ARROW_SHADOW_BOUNDS: Dp = 12.dp

private val ROW_ARROW_ELEVATION = 6.dp
private val ROW_ARROW_ICON_SIZE = 24.dp
private const val ROW_ARROW_DISABLED_ICON_ALPHA = 0.38f

/**
 * One round arrow button for a sideways row. It is an internal pointer-only control: it has no
 * semantics, takes no focus and uses its own mouse gesture so a fading or disabled button can pass
 * clicks through or swallow them without affecting cards underneath.
 *
 * [alpha] is read in the layer block so the fade does not recompose the button every frame.
 * [size] is the 40 dp circle, reduced when the row is shorter than 40 dp.
 */
@Composable
internal fun RowArrowButton(
    direction: RowArrowDirection,
    enabled: Boolean,
    takesClicks: Boolean,
    hovered: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: Dp = ROW_ARROW_SIZE,
    alpha: () -> Float = { 1f },
) {
    val colorScheme = MaterialTheme.colorScheme
    val inverseSurface = colorScheme.inverseSurface
    val inverseOnSurface = colorScheme.inverseOnSurface
    val interactionSource = remember { MutableInteractionSource() }
    val currentOnClick = rememberUpdatedState(onClick)
    val rippleIndication = ripple(color = inverseOnSurface)
    val forwardTurn = if (LocalLayoutDirection.current == LayoutDirection.Ltr) -90f else 90f
    val turn = if (direction == RowArrowDirection.Next) forwardTurn else -forwardTurn
    val iconPainter = rememberVectorPainter(SageIcon.Caret.vector())
    val iconTint = if (enabled) {
        inverseOnSurface
    } else {
        inverseOnSurface.copy(alpha = ROW_ARROW_DISABLED_ICON_ALPHA)
    }

    LaunchedEffect(enabled, hovered, interactionSource) {
        if (enabled && hovered) {
            val enter = HoverInteraction.Enter()
            interactionSource.emit(enter)
            try {
                awaitCancellation()
            } finally {
                interactionSource.emit(HoverInteraction.Exit(enter))
            }
        }
    }

    Box(
        modifier = modifier
            .clearAndSetSemantics { hideFromAccessibility() }
            .size(size + ROW_ARROW_SHADOW_BOUNDS * 2)
            .graphicsLayer { this.alpha = alpha() },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .size(size)
                .shadow(elevation = ROW_ARROW_ELEVATION, shape = CircleShape)
                .clip(CircleShape)
                .drawBehind { drawRect(inverseSurface) }
                .then(if (enabled) Modifier.indication(interactionSource, rippleIndication) else Modifier)
                .then(
                    if (takesClicks) {
                        Modifier.pointerInput(enabled, interactionSource) {
                            awaitEachGesture {
                                val down = awaitFirstDown(requireUnconsumed = false)
                                if (down.type != PointerType.Mouse) return@awaitEachGesture
                                down.consume()
                                val press = if (enabled) PressInteraction.Press(down.position) else null
                                if (press != null) interactionSource.tryEmit(press)
                                var released = false
                                try {
                                    val up = waitForUpOrCancellation()
                                    if (up != null) {
                                        up.consume()
                                        released = true
                                    }
                                } finally {
                                    if (press != null) {
                                        if (released) {
                                            interactionSource.tryEmit(PressInteraction.Release(press))
                                        } else {
                                            interactionSource.tryEmit(PressInteraction.Cancel(press))
                                        }
                                    }
                                }
                                if (released && enabled) currentOnClick.value()
                            }
                        }
                    } else {
                        Modifier
                    },
                ),
            contentAlignment = Alignment.Center,
        ) {
            Box(
                modifier = Modifier
                    .size(ROW_ARROW_ICON_SIZE)
                    .rotate(turn)
                    .paint(iconPainter, colorFilter = ColorFilter.tint(iconTint)),
            )
        }
    }
}
