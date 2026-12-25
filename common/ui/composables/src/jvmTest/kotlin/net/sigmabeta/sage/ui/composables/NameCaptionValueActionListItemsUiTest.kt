package net.sigmabeta.sage.ui.composables

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertHasNoClickAction
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import net.sigmabeta.sage.appcomm.ActionSink
import net.sigmabeta.sage.appcomm.SageAction
import net.sigmabeta.sage.components.ListModel
import net.sigmabeta.sage.components.NameCaptionValueActionListModel
import net.sigmabeta.sage.ui.MapStringProvider
import net.sigmabeta.sage.ui.SageComponentStrings
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@OptIn(ExperimentalTestApi::class)
class NameCaptionValueActionListItemsUiTest {
    private val rowPadding = PaddingValues(horizontal = 16.dp)
    private val sent = mutableListOf<SageAction>()
    private var models by mutableStateOf(emptyList<ListModel>())
    private var pixelDensity = 1f

    private data object RunAction : SageAction()

    private fun row(
        name: String = "Build worker 1",
        caption: String = "Memory 4 GiB · Storage 16 GiB",
        value: String = "Free",
        buttonLabel: String = "Run",
        buttonEnabled: Boolean = true,
        error: String = "",
        dataId: Long = 1L,
    ) = NameCaptionValueActionListModel(
        dataId = dataId,
        name = name,
        caption = caption,
        value = value,
        buttonLabel = buttonLabel,
        buttonAction = RunAction,
        buttonEnabled = buttonEnabled,
        error = error,
    )

    private fun ComposeUiTest.show(
        vararg initial: ListModel,
        width: Dp = 800.dp,
        padding: PaddingValues = rowPadding,
    ) {
        models = initial.toList()
        setContent {
            MaterialTheme {
                BoxWithConstraints {
                    val host = LocalDensity.current
                    val density = Density(
                        density = minOf(host.density, constraints.maxWidth / width.value),
                        fontScale = host.fontScale,
                    )
                    pixelDensity = density.density
                    CompositionLocalProvider(LocalDensity provides density) {
                        ProvideSageRenderers(
                            stringProvider = MapStringProvider(SageComponentStrings.english) { it.toString() },
                        ) {
                            Column(
                                modifier = Modifier
                                    .width(width)
                                    .background(MaterialTheme.colorScheme.background),
                            ) {
                                models.forEach { model ->
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .testTag("row-${model.dataId}"),
                                    ) {
                                        model.Content(
                                            sink = ActionSink { sent += it },
                                            debug = false,
                                            mod = Modifier,
                                            pad = padding,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
        waitForIdle()
    }

    private fun ComposeUiTest.dpToPx(value: Float): Float = value * pixelDensity

    private fun ComposeUiTest.boundsOf(text: String) =
        onNodeWithText(text, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot

    private fun ComposeUiTest.buttonBounds(text: String) =
        onNodeWithText(text).fetchSemanticsNode().boundsInRoot

    @Test
    fun `narrow row puts value above button end aligned`() = runComposeUiTest {
        show(
            row(value = "In use", buttonLabel = "Release"),
            width = 360.dp,
        )
        val value = boundsOf("In use")
        val button = buttonBounds("Release")
        assertTrue(value.bottom <= button.top, "value bottom ${value.bottom} vs button top ${button.top}")
        val gap = button.top - value.bottom
        assertTrue(
            abs(gap - dpToPx(4f)) <= pixelDensity,
            "expected 4 dp between value and button, got $gap px at density $pixelDensity",
        )
        assertTrue(
            abs(value.right - button.right) <= pixelDensity,
            "value right ${value.right} vs button right ${button.right}",
        )
        val contentRight = dpToPx(360f - 16f)
        assertTrue(
            abs(button.right - contentRight) <= dpToPx(1f),
            "button right ${button.right} vs content right $contentRight",
        )
    }

    @Test
    fun `wide row puts value beside button on one line 16 dp before it`() = runComposeUiTest {
        show(row(value = "Free", buttonLabel = "Claim"), width = 800.dp)
        val value = boundsOf("Free")
        val button = buttonBounds("Claim")
        val gap = button.left - value.right
        assertTrue(
            abs(gap - dpToPx(16f)) <= pixelDensity,
            "expected 16 dp between value and button, got $gap px at density $pixelDensity",
        )
        val valueCenter = (value.top + value.bottom) / 2f
        val buttonCenter = (button.top + button.bottom) / 2f
        assertTrue(
            abs(valueCenter - buttonCenter) <= dpToPx(1f),
            "value center $valueCenter vs button center $buttonCenter",
        )
    }

    @Test
    fun `row switches arrangement at 600 dp of its own width`() = runComposeUiTest {
        val noPadding = PaddingValues(0.dp)
        show(row(value = "Status", buttonLabel = "Act"), width = 599.dp, padding = noPadding)
        val narrowValue = boundsOf("Status")
        val narrowButton = buttonBounds("Act")
        assertTrue(narrowValue.bottom <= narrowButton.top, "599 dp should stack value above button")
    }

    @Test
    fun `row at exactly 600 dp places value beside button`() = runComposeUiTest {
        val noPadding = PaddingValues(0.dp)
        show(row(value = "Status", buttonLabel = "Act"), width = 600.dp, padding = noPadding)
        val value = boundsOf("Status")
        val button = buttonBounds("Act")
        assertTrue(value.top < button.bottom && value.bottom > button.top, "600 dp should share one line")
        assertTrue(button.left > value.right, "value ${value.right} vs button ${button.left}")
    }

    @Test
    fun `button has 12 dp horizontal content padding`() = runComposeUiTest {
        show(row(buttonLabel = "Confirm"), width = 800.dp)
        val label = boundsOf("Confirm")
        val button = buttonBounds("Confirm")
        val horizontalPadding = button.width - label.width
        assertTrue(
            abs(horizontalPadding - dpToPx(24f)) <= dpToPx(1f),
            "expected 24 dp total horizontal padding, got $horizontalPadding px at density $pixelDensity",
        )
    }

    @Test
    fun `button meets 48 dp touch target`() = runComposeUiTest {
        show(row(buttonLabel = "Go"), width = 800.dp)
        val button = buttonBounds("Go")
        val minTarget = dpToPx(48f)
        assertTrue(button.height >= minTarget - pixelDensity, "button height ${button.height} < $minTarget")
        assertTrue(button.width >= minTarget - pixelDensity, "button width ${button.width} < $minTarget")
    }

    @Test
    fun `row is not clickable and only the enabled button sends its action`() = runComposeUiTest {
        show(row(buttonLabel = "Run"), width = 800.dp)
        onNodeWithTag("NameCaptionValueActionListModel").assertHasNoClickAction()
        onNodeWithText("Run").assertIsEnabled().performClick()
        assertEquals(listOf<SageAction>(RunAction), sent)
    }

    @Test
    fun `disabled button sends nothing`() = runComposeUiTest {
        show(row(buttonLabel = "Run", buttonEnabled = false), width = 800.dp)
        onNodeWithText("Run").assertIsNotEnabled().performClick()
        assertTrue(sent.isEmpty(), "Sent actions: $sent")
    }

    @Test
    fun `error line appears under the row and blank error hides it`() = runComposeUiTest {
        show(
            row(error = "The request was refused.", buttonLabel = "Act", dataId = 1L),
            row(error = "   ", buttonLabel = "Other", dataId = 2L),
            width = 360.dp,
        )
        val error = boundsOf("The request was refused.")
        val button = buttonBounds("Act")
        assertTrue(
            error.top >= button.bottom - pixelDensity,
            "error top ${error.top} vs button bottom ${button.bottom}",
        )
        val node = onNodeWithText("The request was refused.", useUnmergedTree = true).fetchSemanticsNode()
        assertEquals(LiveRegionMode.Polite, node.config[SemanticsProperties.LiveRegion])
        onNodeWithText("   ").assertDoesNotExist()
    }

    @Test
    fun `long name stays on one line and stays within the row`() = runComposeUiTest {
        val longName = "A very long runner name that cannot fit on a single line ".repeat(3).trim()
        show(
            row(name = "Short", dataId = 1L),
            row(name = longName, dataId = 2L),
            width = 360.dp,
        )
        val short = boundsOf("Short")
        val long = boundsOf(longName)
        assertTrue(
            abs(long.height - short.height) <= pixelDensity,
            "long name height ${long.height} vs one line ${short.height}",
        )
        assertTrue(long.right <= dpToPx(360f - 16f) + 1f, "name runs past the row: $long")
    }

    @Test
    fun `long caption wraps to at most two lines`() = runComposeUiTest {
        val twoLineCaption = "Memory 4 GiB · Storage 16 GiB · " + "more detail ".repeat(30)
        val tooLongCaption = "Memory 4 GiB · " + "very long caption text ".repeat(80)
        show(
            row(caption = "Short caption", dataId = 1L),
            row(caption = twoLineCaption, dataId = 2L),
            row(caption = tooLongCaption, dataId = 3L),
            width = 360.dp,
        )
        val short = boundsOf("Short caption")
        val twoLines = boundsOf(twoLineCaption)
        val capped = boundsOf(tooLongCaption)
        assertTrue(twoLines.height > short.height, "long caption ${twoLines.height} vs short ${short.height}")
        assertTrue(
            abs(capped.height - twoLines.height) <= pixelDensity,
            "caption exceeded two lines: ${capped.height} vs ${twoLines.height}",
        )
        assertTrue(capped.right <= dpToPx(360f - 16f) + 1f, "caption runs past the row: $capped")
    }

    @Test
    fun `long value ellipsizes on one line and keeps the button on screen`() = runComposeUiTest {
        val longValue = "Status with a great deal of detail that cannot fit in the trailing area"
        show(
            row(value = "Short", buttonLabel = "Go", dataId = 1L),
            row(value = longValue, buttonLabel = "Act", dataId = 2L),
            width = 360.dp,
        )
        val short = boundsOf("Short")
        val long = boundsOf(longValue)
        assertTrue(
            abs(long.height - short.height) <= pixelDensity,
            "long value height ${long.height} vs one line ${short.height}",
        )
        val button = buttonBounds("Act")
        assertTrue(long.left >= 0f, "value starts before the row: $long")
        assertTrue(button.right <= dpToPx(360f - 16f) + 1f, "button pushed off the row: $button")
    }
}
