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
import net.sigmabeta.sage.components.SliderListModel
import net.sigmabeta.sage.components.StepControl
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
        SampleWithSteppers()
        SampleWithoutSteppers()
        SampleWithDisabledStep()
    }
}

@Composable
private fun SampleWithSteppers() {
    SliderListItem(
        SliderListModel(
            settingId = "slider-with-steps",
            name = "Volume",
            value = 40f,
            valueRange = 0f..100f,
            steps = 9,
            onValueChange = { SageAction.Noop },
            sliderContentDescription = "Adjust volume",
            valueText = "40",
            decrease = StepControl(action = SageAction.Noop, contentDescription = "Decrease volume"),
            increase = StepControl(action = SageAction.Noop, contentDescription = "Increase volume"),
        ),
        PreviewActionSink {},
        Modifier,
        PaddingValues(horizontal = 16.dp),
    )
}

@Composable
private fun SampleWithoutSteppers() {
    SliderListItem(
        SliderListModel(
            settingId = "slider-without-steps",
            name = "Brightness",
            value = 25f,
            valueRange = 0f..100f,
            onValueChange = { SageAction.Noop },
            sliderContentDescription = "Adjust brightness",
        ),
        PreviewActionSink {},
        Modifier,
        PaddingValues(horizontal = 16.dp),
    )
}

@Composable
private fun SampleWithDisabledStep() {
    SliderListItem(
        SliderListModel(
            settingId = "slider-disabled-step",
            name = "Minimum amount",
            value = 0f,
            valueRange = 0f..100f,
            onValueChange = { SageAction.Noop },
            sliderContentDescription = "Adjust minimum amount",
            valueText = "0",
            decrease = StepControl(
                action = SageAction.Noop,
                enabled = false,
                contentDescription = "Decrease minimum amount",
            ),
            increase = StepControl(action = SageAction.Noop, contentDescription = "Increase minimum amount"),
        ),
        PreviewActionSink {},
        Modifier,
        PaddingValues(horizontal = 16.dp),
    )
}
