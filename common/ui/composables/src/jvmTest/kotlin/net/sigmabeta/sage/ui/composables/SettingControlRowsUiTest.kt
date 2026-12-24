package net.sigmabeta.sage.ui.composables

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertHasNoClickAction
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.dp
import net.sigmabeta.sage.appcomm.ActionSink
import net.sigmabeta.sage.appcomm.SageAction
import net.sigmabeta.sage.components.ListModel
import net.sigmabeta.sage.components.SliderListModel
import net.sigmabeta.sage.components.StepControl
import net.sigmabeta.sage.components.StepperListModel
import net.sigmabeta.sage.ui.MapStringProvider
import net.sigmabeta.sage.ui.SageComponentStrings
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@OptIn(ExperimentalTestApi::class)
class SettingControlRowsUiTest {
    private val rowPadding = PaddingValues(horizontal = 16.dp)
    private val sent = mutableListOf<SageAction>()

    private data object Decrease : SageAction()
    private data object Increase : SageAction()
    private data class Moved(val v: Float) : SageAction()
    private data object Finished : SageAction()

    private fun slider(
        settingId: String = "volume",
        valueText: String? = "40",
        decreaseEnabled: Boolean = true,
        increaseEnabled: Boolean = false,
        onValueChangeFinished: SageAction = SageAction.Noop,
    ) = SliderListModel(
        settingId = settingId,
        name = "Volume",
        value = 40f,
        valueRange = 0f..100f,
        onValueChange = { Moved(it) },
        sliderContentDescription = "Adjust volume",
        valueText = valueText,
        onValueChangeFinished = onValueChangeFinished,
        decrease = StepControl(
            action = Decrease,
            enabled = decreaseEnabled,
            contentDescription = "Decrease volume",
        ),
        increase = StepControl(
            action = Increase,
            enabled = increaseEnabled,
            contentDescription = "Increase volume",
        ),
    )

    private fun stepper(
        settingId: String = "tempo",
        decreaseEnabled: Boolean = true,
        increaseEnabled: Boolean = false,
    ) = StepperListModel(
        settingId = settingId,
        name = "Tempo",
        valueText = "120",
        decrease = StepControl(
            action = Decrease,
            enabled = decreaseEnabled,
            contentDescription = "Decrease tempo",
        ),
        increase = StepControl(
            action = Increase,
            enabled = increaseEnabled,
            contentDescription = "Increase tempo",
        ),
    )

    private fun ComposeUiTest.render(model: ListModel) {
        setContent {
            MaterialTheme {
                ProvideSageRenderers(
                    stringProvider = MapStringProvider(SageComponentStrings.english) { it.toString() },
                ) {
                    Box(Modifier.width(360.dp).testTag("row")) {
                        model.Content(
                            sink = ActionSink { sent += it },
                            debug = false,
                            mod = Modifier,
                            pad = rowPadding,
                        )
                    }
                }
            }
        }
    }

    @Test
    fun `slider row shows label and has no row click action`() = runComposeUiTest {
        render(slider())
        onNodeWithText("Volume").assertExists()
        onNodeWithTag("SliderListModel").assertHasNoClickAction()
    }

    @Test
    fun `slider row exposes slider content description and state description`() = runComposeUiTest {
        render(slider())
        onNodeWithContentDescription("Adjust volume").assertExists()
        val node = onNodeWithContentDescription("Adjust volume").fetchSemanticsNode()
        assertEquals("40", node.config[SemanticsProperties.StateDescription])
    }

    @Test
    fun `slider set progress sends value action`() = runComposeUiTest {
        render(slider())
        onNodeWithContentDescription("Adjust volume")
            .performSemanticsAction(SemanticsActions.SetProgress) { setProgress ->
                check(setProgress(60f))
            }
        assertEquals(listOf<SageAction>(Moved(60f)), sent.filterNot { it == SageAction.Noop })
    }

    @Test
    fun `the slider stays at the model's value until the model changes`() = runComposeUiTest {
        var model by mutableStateOf(slider())
        setContent {
            MaterialTheme { SliderListItem(model, ActionSink { sent += it }, Modifier, PaddingValues(0.dp)) }
        }
        fun range() = onNodeWithContentDescription("Adjust volume").fetchSemanticsNode()
            .config[SemanticsProperties.ProgressBarRangeInfo]
        onNodeWithContentDescription("Adjust volume")
            .performSemanticsAction(SemanticsActions.SetProgress) { setProgress -> assertTrue(setProgress(60f)) }
        waitForIdle()
        assertEquals(40f, range().current)

        model = model.copy(value = 60f)
        waitForIdle()
        assertEquals(60f, range().current)

        model = model.copy(value = 150f, valueRange = 0f..200f, steps = 3)
        waitForIdle()
        assertEquals(ProgressBarRangeInfo(150f, 0f..200f, 3), range())
    }

    @Test
    fun `slider on value change finished reaches the sink`() = runComposeUiTest {
        render(slider(onValueChangeFinished = Finished))
        onNodeWithContentDescription("Adjust volume")
            .performSemanticsAction(SemanticsActions.SetProgress) { setProgress ->
                check(setProgress(60f))
            }
        assertTrue(Finished in sent, "Sent actions: $sent")
    }

    @Test
    fun `slider row step buttons carry descriptions and enabled state`() = runComposeUiTest {
        render(slider(decreaseEnabled = true, increaseEnabled = false))
        onNodeWithContentDescription("Decrease volume").assertIsEnabled()
        onNodeWithContentDescription("Increase volume").assertIsNotEnabled()
    }

    @Test
    fun `tapping slider row step buttons sends enabled action only`() = runComposeUiTest {
        render(slider(decreaseEnabled = true, increaseEnabled = false))
        onNodeWithContentDescription("Decrease volume").performClick()
        assertEquals(listOf<SageAction>(Decrease), sent)
        onNodeWithContentDescription("Increase volume").performClick()
        assertEquals(listOf<SageAction>(Decrease), sent)
    }

    @Test
    fun `stepper row shows label and has no row click action`() = runComposeUiTest {
        render(stepper())
        onNodeWithText("Tempo").assertExists()
        onNodeWithTag("StepperListModel").assertHasNoClickAction()
    }

    @Test
    fun `stepper row step buttons carry descriptions and enabled state`() = runComposeUiTest {
        render(stepper(decreaseEnabled = false, increaseEnabled = true))
        onNodeWithContentDescription("Decrease tempo").assertIsNotEnabled()
        onNodeWithContentDescription("Increase tempo").assertIsEnabled()
    }

    @Test
    fun `tapping stepper row step buttons sends enabled action only`() = runComposeUiTest {
        render(stepper(decreaseEnabled = false, increaseEnabled = true))
        onNodeWithContentDescription("Decrease tempo").performClick()
        assertTrue(sent.isEmpty())
        onNodeWithContentDescription("Increase tempo").performClick()
        assertEquals(listOf<SageAction>(Increase), sent)
    }

    @Test
    fun `slider row omits step buttons when not configured`() = runComposeUiTest {
        render(slider().copy(decrease = null, increase = null, valueText = null))
        onNodeWithContentDescription("Decrease volume").assertDoesNotExist()
        onNodeWithContentDescription("Increase volume").assertDoesNotExist()
    }
}
