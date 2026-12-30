package net.sigmabeta.sage.ui.composables

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertHasNoClickAction
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import net.sigmabeta.sage.appcomm.ActionSink
import net.sigmabeta.sage.appcomm.SageAction
import net.sigmabeta.sage.components.ListModel
import net.sigmabeta.sage.components.SummaryLineListModel
import net.sigmabeta.sage.ui.MapStringProvider
import net.sigmabeta.sage.ui.SageComponentStrings
import net.sigmabeta.sage.ui.typography.sageTypography
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(ExperimentalTestApi::class)
class SummaryLineUiTest {
    private data object OpenLine : SageAction()

    private val rowPadding = PaddingValues(horizontal = 16.dp)
    private val sent = mutableListOf<SageAction>()
    private var models by mutableStateOf(emptyList<ListModel>())

    @Composable
    private fun TestTheme(fontScale: Float? = null, content: @Composable () -> Unit) {
        val density = LocalDensity.current
        val scaledDensity = if (fontScale == null) {
            density
        } else {
            Density(density.density, fontScale = fontScale)
        }
        CompositionLocalProvider(LocalDensity provides scaledDensity) {
            MaterialTheme(typography = sageTypography(FontFamily.Default, FontFamily.Default)) {
                ProvideSageRenderers(
                    stringProvider = MapStringProvider(SageComponentStrings.english) { it.toString() },
                    content = content,
                )
            }
        }
    }

    private fun ComposeUiTest.show(
        vararg initial: ListModel,
        width: Dp = 360.dp,
        fontScale: Float? = null,
    ) {
        models = initial.toList()
        sent.clear()
        setContent {
            TestTheme(fontScale) {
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
                                pad = rowPadding,
                            )
                        }
                    }
                }
            }
        }
    }

    private fun ComposeUiTest.textLayoutOf(text: String): TextLayoutResult {
        val node = onNodeWithText(text).fetchSemanticsNode()
        val results = mutableListOf<TextLayoutResult>()
        val action = checkNotNull(node.config[SemanticsActions.GetTextLayoutResult].action) {
            "text node has no GetTextLayoutResult action"
        }
        assertTrue(action(results), "GetTextLayoutResult failed for $text")
        return results.single()
    }

    @Test
    fun `tappable line has button role click label and sends its action`() = runComposeUiTest {
        val text = "3 ready, 1 paused"
        show(
            SummaryLineListModel(
                dataId = 1L,
                text = text,
                clickAction = OpenLine,
                clickLabel = "Open printers",
            ),
        )
        val node = onNodeWithTag("SummaryLineListModel").fetchSemanticsNode()
        val onClick = node.config[SemanticsActions.OnClick]

        assertEquals(Role.Button, node.config.getOrNull(SemanticsProperties.Role))
        assertEquals("Open printers", onClick.label)
        assertEquals(listOf(text), node.config[SemanticsProperties.Text].map { it.text })
        onNodeWithTag("SummaryLineListModel").assertHasClickAction()
        onNodeWithTag("SummaryLineListModel").performClick()
        assertEquals(listOf<SageAction>(OpenLine), sent)
    }

    @Test
    fun `noop line is plain text`() = runComposeUiTest {
        val text = "2 open"
        show(
            SummaryLineListModel(
                dataId = 1L,
                text = text,
                clickAction = SageAction.Noop,
            ),
        )
        val node = onNodeWithTag("SummaryLineListModel").fetchSemanticsNode()

        assertNull(node.config.getOrNull(SemanticsProperties.Role))
        assertTrue(SemanticsActions.OnClick !in node.config, "plain line has a click action")
        assertEquals(listOf(text), node.config[SemanticsProperties.Text].map { it.text })
        onNodeWithTag("SummaryLineListModel").assertHasNoClickAction()
        onNodeWithTag("SummaryLineListModel").performClick()
        assertTrue(sent.isEmpty(), "plain line sent $sent")
    }

    @Test
    fun `single line is 36 dp tall under sage typography`() = runComposeUiTest {
        show(SummaryLineListModel(dataId = 1L, text = "2 open"))
        val node = onNodeWithTag("SummaryLineListModel").fetchSemanticsNode()
        val px = density.density

        assertEquals(36f * px, node.boundsInRoot.height, 1.5f, "plain line height")
    }

    @Test
    fun `long line wraps at a narrow width and is never cut`() = runComposeUiTest {
        val short = "2 open"
        val long = "3 ready, 1 paused, 2 waiting, 1 stopped, 1 offline, 1 in maintenance, 1 on order"
        show(
            SummaryLineListModel(dataId = 1L, text = short),
            SummaryLineListModel(dataId = 2L, text = long),
            width = 200.dp,
        )
        val shortNode = onNodeWithText(short).fetchSemanticsNode()
        val longNode = onNodeWithText(long).fetchSemanticsNode()
        val shortLayout = textLayoutOf(short)
        val longLayout = textLayoutOf(long)
        val px = density.density

        assertEquals(listOf(long), longNode.config[SemanticsProperties.Text].map { it.text })
        assertTrue(
            longLayout.lineCount > 2,
            "long line should wrap past two lines, got ${longLayout.lineCount}",
        )
        assertFalse(longLayout.hasVisualOverflow, "long line is visually cut")
        assertFalse(shortLayout.hasVisualOverflow, "short line is visually cut")
        assertTrue(
            longNode.boundsInRoot.height >= shortNode.boundsInRoot.height + 18f * px,
            "long line wraps: ${longNode.boundsInRoot.height}px vs short ${shortNode.boundsInRoot.height}px",
        )
        assertTrue(
            longNode.boundsInRoot.width <= 200f * px + 1f,
            "long line fits the narrow row: ${longNode.boundsInRoot.width}px",
        )
        assertEquals(listOf(short), shortNode.config[SemanticsProperties.Text].map { it.text })
    }

    @Test
    fun `tappable line has at least a 48 dp touch target`() = runComposeUiTest {
        show(
            SummaryLineListModel(
                dataId = 1L,
                text = "2 open",
                clickAction = OpenLine,
                clickLabel = "Open details",
            ),
        )
        waitForIdle()
        val node = onNodeWithTag("SummaryLineListModel").fetchSemanticsNode()
        val px = density.density

        assertEquals(36f * px, node.boundsInRoot.height, 1.5f, "line layout height")
        assertTrue(
            node.touchBoundsInRoot.height >= 48f * px - 0.5f,
            "touch target height ${node.touchBoundsInRoot.height}px < ${48f * px}px",
        )
    }
}
