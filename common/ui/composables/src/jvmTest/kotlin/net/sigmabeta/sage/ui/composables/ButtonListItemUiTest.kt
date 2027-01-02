package net.sigmabeta.sage.ui.composables

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.PixelMap
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.click
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import net.sigmabeta.sage.appcomm.ActionSink
import net.sigmabeta.sage.appcomm.SageAction
import net.sigmabeta.sage.components.ButtonEmphasis
import net.sigmabeta.sage.components.ButtonListModel
import net.sigmabeta.sage.ui.MapStringProvider
import net.sigmabeta.sage.ui.SageComponentStrings
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

/** How tall a button is for its `rows`; [FormListItemsUiTest] has what every form button does. */
@OptIn(ExperimentalTestApi::class)
class ButtonListItemUiTest {
    private val rowPadding = PaddingValues(horizontal = 16.dp)
    private val sent = mutableListOf<SageAction>()
    private var models by mutableStateOf(emptyList<ButtonListModel>())

    private data object Continue : SageAction()

    private fun button(
        dataId: Long,
        rows: Int = 1,
        emphasis: ButtonEmphasis = ButtonEmphasis.PRIMARY,
        enabled: Boolean = true,
        label: String = "Button $dataId",
    ) = ButtonListModel(label, Continue, enabled, dataId, emphasis, rows)

    @Composable
    private fun TestTheme(content: @Composable () -> Unit) {
        MaterialTheme {
            ProvideSageRenderers(
                stringProvider = MapStringProvider(SageComponentStrings.english) { it.toString() },
                renderers = SageRenderers(),
                content = content,
            )
        }
    }

    /** [models] in a column, each in a box tagged with its id. */
    @Composable
    private fun Rows(padding: PaddingValues = rowPadding) = TestTheme {
        Column(Modifier.width(360.dp).background(MaterialTheme.colorScheme.background)) {
            models.forEach { model ->
                Box(Modifier.fillMaxWidth().testTag("row-${model.dataId}")) {
                    model.Content(sink = ActionSink { sent += it }, debug = false, mod = Modifier, pad = padding)
                }
            }
        }
    }

    private fun ComposeUiTest.heightOf(rowId: Long): Int =
        onNodeWithTag("row-$rowId").fetchSemanticsNode().size.height

    private fun ComposeUiTest.pixelsOf(rowId: Long): PixelMap =
        onNodeWithTag("row-$rowId").captureToImage().toPixelMap()

    private fun ComposeUiTest.assertStacks(look: String) {
        waitForIdle()
        val stacked = heightOf(1L) + heightOf(2L)
        assertEquals(stacked, heightOf(3L), "two rows, $look")
        assertEquals(stacked + heightOf(1L), heightOf(4L), "three rows, $look")
    }

    @Test
    fun `a taller button is as tall as the stacked buttons it stands for`() = runComposeUiTest {
        setContent { Rows() }
        ButtonEmphasis.entries.forEach { emphasis ->
            listOf(true, false).forEach { enabled ->
                models = listOf(1, 1, 2, 3).mapIndexed { index, rows -> button(index + 1L, rows, emphasis, enabled) }
                assertStacks("$emphasis, enabled $enabled")
            }
        }
    }

    @Test
    fun `the list's own padding between stacked buttons counts`() = runComposeUiTest {
        models = listOf(1, 1, 2, 3).mapIndexed { index, rows -> button(index + 1L, rows) }
        setContent { Rows(PaddingValues(start = 16.dp, top = 3.dp, end = 16.dp, bottom = 5.dp)) }
        assertStacks("padded")
    }

    @Test
    fun `a taller button is as tall as the stacked buttons at fractional densities`() = runComposeUiTest {
        var scale by mutableStateOf(1f)
        var padding by mutableStateOf(rowPadding)
        models = listOf(1, 1, 2, 3).mapIndexed { index, rows -> button(index + 1L, rows) }
        setContent {
            CompositionLocalProvider(LocalDensity provides Density(scale, fontScale = 1f)) {
                // The rows are taller than the window here, which would squeeze the last ones.
                Box(Modifier.wrapContentHeight(unbounded = true)) { Rows(padding) }
            }
        }
        val paddings = listOf(rowPadding, PaddingValues(start = 16.dp, top = 3.4.dp, end = 16.dp, bottom = 5.4.dp))
        val failures = listOf(2.8125f, 2.4375f).flatMap { density ->
            paddings.mapNotNull { listPadding ->
                scale = density
                padding = listPadding
                runCatching { assertStacks("density $density, $listPadding") }.exceptionOrNull()?.message
            }
        }
        assertEquals(emptyList(), failures)
    }

    @Test
    fun `a two-row button grows with a large font and keeps its label whole`() = runComposeUiTest {
        val label = "Use another account"
        models = listOf(button(1L, label = label), button(2L, rows = 2, label = label))
        setContent {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale = 3f)) {
                Rows()
            }
        }
        assertEquals(heightOf(1L) * 2, heightOf(2L))
        val labels = onAllNodesWithText(label, useUnmergedTree = true)
        assertEquals(labels[0].getUnclippedBoundsInRoot().height, labels[1].getUnclippedBoundsInRoot().height)
    }

    @Test
    fun `a two-row button fills its height but for the outer padding and centres its label`() = runComposeUiTest {
        models = listOf(button(1L, rows = 2))
        setContent { Rows() }
        val pixels = pixelsOf(1L)
        val edge = with(density) { 8.dp.roundToPx() }
        // Left of the label and right of the rounded corner.
        val x = pixels.width / 4
        val background = pixels[x, 0]
        val fill = pixels[x, pixels.height / 2]
        assertNotEquals(background, fill)
        assertEquals(background, pixels[x, edge - 2])
        assertEquals(fill, pixels[x, edge + 1])
        assertEquals(fill, pixels[x, pixels.height - edge - 2])
        assertEquals(background, pixels[x, pixels.height - edge + 1])

        val row = onNodeWithTag("row-1").getUnclippedBoundsInRoot()
        val label = onNodeWithText("Button 1", useUnmergedTree = true).getUnclippedBoundsInRoot()
        assertEquals((row.top + row.bottom).value / 2, (label.top + label.bottom).value / 2, absoluteTolerance = 1f)
    }

    @Test
    fun `a two-row button is clickable from top to bottom`() = runComposeUiTest {
        models = listOf(button(1L, rows = 2, emphasis = ButtonEmphasis.SECONDARY))
        setContent { Rows() }
        val inside = with(density) { 10.dp.toPx() }
        onNodeWithTag("row-1").performTouchInput { click(Offset(centerX, inside)) }
        assertEquals(listOf<SageAction>(Continue), sent, "near the top")
        onNodeWithTag("row-1").performTouchInput { click(Offset(centerX, height - inside)) }
        assertEquals(listOf<SageAction>(Continue, Continue), sent, "near the bottom")
    }

    @Test
    fun `a one-row button is drawn as Material's own is`() = runComposeUiTest {
        models = listOf(button(1L, label = "Continue"))
        setContent {
            Column {
                Rows()
                TestTheme {
                    Box(Modifier.width(360.dp).background(MaterialTheme.colorScheme.background).testTag("row-2")) {
                        Button(onClick = {}, Modifier.fillMaxWidth().padding(rowPadding).padding(vertical = 8.dp)) {
                            Text("Continue")
                        }
                    }
                }
            }
        }
        val expected = pixelsOf(2L)
        val actual = pixelsOf(1L)
        assertEquals(expected.width to expected.height, actual.width to actual.height)
        assertTrue(expected.buffer.contentEquals(actual.buffer), "the pixels differ")
    }
}
