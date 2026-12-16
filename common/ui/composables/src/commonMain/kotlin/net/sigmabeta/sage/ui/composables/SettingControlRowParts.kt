package net.sigmabeta.sage.ui.composables

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import net.sigmabeta.sage.appcomm.ActionSink
import net.sigmabeta.sage.components.StepControl
import net.sigmabeta.sage.ui.Icon as SageIcon
import net.sigmabeta.sage.ui.vector

private val STEPPER_VALUE_MIN_WIDTH = 48.dp

@Composable
internal fun StepButton(
    step: StepControl,
    icon: SageIcon,
    actionSink: ActionSink,
) {
    IconButton(
        onClick = { actionSink.sendAction(step.action) },
        enabled = step.enabled,
    ) {
        Icon(
            imageVector = icon.vector(),
            contentDescription = step.contentDescription,
        )
    }
}

@Composable
internal fun StepperValue(value: String) {
    Box(
        modifier = Modifier.widthIn(min = STEPPER_VALUE_MIN_WIDTH),
        contentAlignment = Alignment.CenterEnd,
    ) {
        TextValue(value = value)
    }
}
