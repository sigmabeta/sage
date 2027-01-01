package net.sigmabeta.sage.ui.library

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import net.sigmabeta.sage.appcomm.ActionSink
import net.sigmabeta.sage.library.screens.ScanCardStatus
import net.sigmabeta.sage.library.screens.ScanStatusCardListModel

/**
 * Renders [ScanStatusCardListModel]: a header with the scan's status, and under it the entries the scan changed, on a
 * shelf that scrolls sideways to the card's edges.
 *
 * A tap outside the entries sends the model's `dismissAction`, or its `openAction` while there is none. So does one on
 * an entry that can't be opened. The header is that tap's stop for a keyboard and a screen reader, and each entry is a
 * stop of its own after it.
 */
@Composable
fun ScanStatusCard(
    model: ScanStatusCardListModel,
    actionSink: ActionSink,
    modifier: Modifier = Modifier,
    padding: PaddingValues = PaddingValues(),
) {
    val motion = rememberScanCardMotion()
    val containerColor by animateColorAsState(
        targetValue = if (model.status == ScanCardStatus.FAILED) {
            MaterialTheme.colorScheme.errorContainer
        } else {
            MaterialTheme.colorScheme.surfaceContainer
        },
        animationSpec = motion.change(),
        label = "ScanStatusCard.containerColor",
    )
    val interactionSource = remember { MutableInteractionSource() }
    val cardAction = model.dismissAction ?: model.openAction
    val onTap: (() -> Unit)? = cardAction?.let { action -> { actionSink.sendAction(action) } }

    BoxWithConstraints(
        modifier = modifier
            .fillMaxWidth()
            .padding(padding)
            .padding(vertical = CARD_VERTICAL_MARGIN),
    ) {
        val cardWidth = maxWidth
        Surface(
            shape = RoundedCornerShape(CARD_CORNER_RADIUS),
            color = containerColor,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(modifier = Modifier.cardTap(interactionSource, onTap)) {
                ScanCardHeader(
                    model = model,
                    motion = motion,
                    modifier = Modifier.headerStop(interactionSource, model.clickLabel, onTap),
                )
                ScanCardShelf(model = model, cardWidth = cardWidth, motion = motion, actionSink = actionSink)
                Spacer(modifier = Modifier.height(CARD_PADDING))
            }
        }
    }
}

/**
 * The card's tap as a button, without a highlight of its own: [cardTap] draws that over the whole card. Only the header
 * has it, or the shelf would be part of the button for a screen reader.
 */
private fun Modifier.headerStop(
    interactionSource: MutableInteractionSource,
    clickLabel: String?,
    onTap: (() -> Unit)?,
): Modifier = if (onTap == null) {
    semantics(mergeDescendants = true) { }
} else {
    clickable(
        interactionSource = interactionSource,
        indication = null,
        onClickLabel = clickLabel,
        role = Role.Button,
        onClick = onTap,
    )
}

/** Takes the taps that neither the header nor an entry took, and draws the highlight of both over the card. */
@Composable
private fun Modifier.cardTap(interactionSource: MutableInteractionSource, onTap: (() -> Unit)?): Modifier {
    val currentOnTap by rememberUpdatedState(onTap)
    if (onTap == null) return this
    return indication(interactionSource, LocalIndication.current)
        .pointerInput(interactionSource) {
            coroutineScope {
                detectTapGestures { position ->
                    launch {
                        val press = PressInteraction.Press(position)
                        interactionSource.emit(press)
                        interactionSource.emit(PressInteraction.Release(press))
                    }
                    currentOnTap?.invoke()
                }
            }
        }
}

/** Between the card's edge and what is on it. */
internal val CARD_PADDING = 16.dp
private val CARD_VERTICAL_MARGIN = 8.dp
private val CARD_CORNER_RADIUS = 16.dp
