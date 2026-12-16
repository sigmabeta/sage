package net.sigmabeta.sage.ui.composables

import android.content.res.Configuration
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import net.sigmabeta.sage.appcomm.SageAction
import net.sigmabeta.sage.components.StepControl
import net.sigmabeta.sage.components.StepperListModel
import net.sigmabeta.sage.ui.composables.previews.PreviewActionSink
import net.sigmabeta.sage.ui.composables.previews.SagePreview

@Preview
@Composable
private fun Light() {
    SagePreview {
        PreviewColumn()
    }
}

@Preview(uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun Dark() {
    SagePreview {
        PreviewColumn()
    }
}

@Composable
private fun PreviewColumn() {
    Column(
        modifier = Modifier.background(
            color = MaterialTheme.colorScheme.background,
        ),
    ) {
        StepperListItem(
            StepperListModel(
                settingId = "stepper-enabled",
                name = "Tempo",
                valueText = "120",
                decrease = StepControl(action = SageAction.Noop, contentDescription = "Decrease tempo"),
                increase = StepControl(action = SageAction.Noop, contentDescription = "Increase tempo"),
            ),
            PreviewActionSink {},
            Modifier,
            PaddingValues(horizontal = 16.dp),
        )
        StepperListItem(
            StepperListModel(
                settingId = "stepper-disabled-decrease",
                name = "Minimum tempo",
                valueText = "40",
                decrease = StepControl(
                    action = SageAction.Noop,
                    enabled = false,
                    contentDescription = "Decrease minimum tempo",
                ),
                increase = StepControl(action = SageAction.Noop, contentDescription = "Increase minimum tempo"),
            ),
            PreviewActionSink {},
            Modifier,
            PaddingValues(horizontal = 16.dp),
        )
    }
}
