package net.sigmabeta.sage.ui.composables

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Slider
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import net.sigmabeta.sage.appcomm.ActionSink
import net.sigmabeta.sage.components.SliderListModel
import net.sigmabeta.sage.ui.Icon as SageIcon
import net.sigmabeta.sage.ui.composables.subs.LabeledThingyLine
import net.sigmabeta.sage.ui.composables.subs.labeledRowPadding

/**
 * The renderer for a [SliderListModel]: a label line (with an optional value text and optional
 * decrease/increase step buttons) above a full-width Material slider. The row itself is not
 * clickable; only the slider and the enabled step buttons take input.
 */
@Composable
fun SliderListItem(
    model: SliderListModel,
    actionSink: ActionSink,
    modifier: Modifier,
    padding: PaddingValues,
) {
    Column(
        modifier = modifier
            .listItemDebugOverlay("SliderListItem")
            .labeledRowPadding(padding),
    ) {
        LabeledThingyLine(
            label = model.name,
            thingy = {
                model.decrease?.let { step ->
                    StepButton(step = step, icon = SageIcon.Minus, actionSink = actionSink)
                }
                model.valueText?.let { valueText ->
                    StepperValue(
                        value = valueText,
                        alignment = if (model.decrease != null && model.increase != null) {
                            Alignment.Center
                        } else {
                            Alignment.CenterEnd
                        },
                    )
                }
                model.increase?.let { step ->
                    StepButton(step = step, icon = SageIcon.Plus, actionSink = actionSink)
                }
            },
        )
        Slider(
            value = model.value,
            onValueChange = { value -> actionSink.sendAction(model.onValueChange(value)) },
            modifier = Modifier
                .fillMaxWidth()
                .semantics {
                    contentDescription = model.sliderContentDescription
                    model.valueText?.let { stateDescription = it }
                },
            valueRange = model.valueRange,
            steps = model.steps,
            onValueChangeFinished = { actionSink.sendAction(model.onValueChangeFinished) },
        )
    }
}
