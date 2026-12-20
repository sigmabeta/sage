package net.sigmabeta.sage.ui.composables

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import net.sigmabeta.sage.appcomm.ActionSink
import net.sigmabeta.sage.components.StepperListModel
import net.sigmabeta.sage.ui.Icon as SageIcon
import net.sigmabeta.sage.ui.composables.subs.LabeledThingyRow

/**
 * The renderer for a [StepperListModel]: a single label row with the value text between a
 * decrease and an increase step button. The row itself is not clickable; only the enabled step
 * buttons take input.
 */
@Composable
fun StepperListItem(
    model: StepperListModel,
    actionSink: ActionSink,
    modifier: Modifier,
    padding: PaddingValues,
) {
    LabeledThingyRow(
        label = model.name,
        thingy = {
            StepButton(step = model.decrease, icon = SageIcon.Minus, actionSink = actionSink)
            StepperValue(value = model.valueText)
            StepButton(step = model.increase, icon = SageIcon.Plus, actionSink = actionSink)
        },
        modifier = modifier.listItemDebugOverlay("StepperListItem"),
        padding = padding,
    )
}
