package net.sigmabeta.sage.ui.composables

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.click
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.dp
import net.sigmabeta.sage.appcomm.ActionSink
import net.sigmabeta.sage.appcomm.SageAction
import net.sigmabeta.sage.components.CtaListModel
import net.sigmabeta.sage.ui.Icon
import net.sigmabeta.sage.ui.MapStringProvider
import net.sigmabeta.sage.ui.SageComponentStrings
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@OptIn(ExperimentalTestApi::class)
class ActionItemUiTest {
    private companion object {
        const val ROW_WIDTH_DP = 360f
        const val ROW_EDGE_DP = 16f
    }

    private data object Open : SageAction()

    private val rowPadding = PaddingValues(horizontal = 16.dp)
    private val sent = mutableListOf<SageAction>()

    @Composable
    private fun TestTheme(content: @Composable () -> Unit) {
        MaterialTheme {
            ProvideSageRenderers(
                stringProvider = MapStringProvider(SageComponentStrings.english) { it.toString() },
                content = content,
            )
        }
    }

    private fun ComposeUiTest.show(vararg initial: CtaListModel) {
        val models = initial.toList()
        setContent {
            TestTheme {
                Column(
                    modifier = Modifier
                        .width(ROW_WIDTH_DP.dp)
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

    private fun ComposeUiTest.boundsOfText(text: String) =
        onNodeWithText(text, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot

    private fun SemanticsNode.textNodes(): List<SemanticsNode> =
        (if (SemanticsProperties.Text in config) listOf(this) else emptyList()) +
            children.flatMap { it.textNodes() }

    @Test
    fun `value is drawn after the name on the one button`() = runComposeUiTest {
        show(
            CtaListModel(
                icon = Icon.Search,
                name = "Download episode",
                clickAction = Open,
                dataId = 1L,
                value = "24.6 MB",
            ),
        )
        onNodeWithText("24.6 MB", useUnmergedTree = true).assertExists()
        val node = onNodeWithTag("CtaListModel").fetchSemanticsNode()
        assertEquals(
            listOf("Download episode", "24.6 MB"),
            node.config[SemanticsProperties.Text].map { it.text },
        )
        onNodeWithTag("CtaListModel").assertHasClickAction()
    }

    @Test
    fun `long name shrinks to ellipsis while the value stays whole`() = runComposeUiTest {
        val value = "4.2 MB"
        val longName = "A very long action name that has to end in an ellipsis before the value"
        show(
            CtaListModel(
                icon = Icon.Search,
                name = longName,
                clickAction = Open,
                dataId = 1L,
                value = value,
            ),
            CtaListModel(
                icon = Icon.Search,
                name = "Save",
                clickAction = Open,
                dataId = 2L,
                value = value,
            ),
        )
        val pxPerDp = density.density
        val rightEdge = (ROW_WIDTH_DP - ROW_EDGE_DP) * pxPerDp
        val values = onAllNodesWithText(value, useUnmergedTree = true).fetchSemanticsNodes()
        assertEquals(2, values.size, "a value in each row")
        val longValue = values.first().boundsInRoot
        val shortValue = values.last().boundsInRoot
        val longNameBounds = boundsOfText(longName)

        assertEquals(shortValue.width, longValue.width, 1.5f, "the value keeps its whole width")
        assertEquals(rightEdge, longValue.right, 1.5f, "the value is end aligned")
        assertTrue(
            longNameBounds.right <= longValue.left,
            "the long name ends before the value: ${longNameBounds.right} vs ${longValue.left}",
        )
        assertTrue(
            longNameBounds.width > 0f && longNameBounds.width < longValue.left - (ROW_EDGE_DP * pxPerDp),
            "the long name takes the width left of the value: ${longNameBounds.width}px",
        )
    }

    @Test
    fun `tapping the value side sends the row's action`() = runComposeUiTest {
        show(
            CtaListModel(
                icon = Icon.Search,
                name = "Download episode",
                clickAction = Open,
                dataId = 1L,
                value = "24.6 MB",
            ),
        )
        val rowBounds = onNodeWithTag("row-1").fetchSemanticsNode().boundsInRoot
        val valueBounds = boundsOfText("24.6 MB")
        onNodeWithTag("row-1").performTouchInput {
            click(Offset(valueBounds.center.x - rowBounds.left, valueBounds.center.y - rowBounds.top))
        }
        waitForIdle()
        assertEquals(listOf<SageAction>(Open), sent)
    }

    @Test
    fun `no value adds no text node`() = runComposeUiTest {
        show(
            CtaListModel(
                icon = Icon.Search,
                name = "Download episode",
                clickAction = Open,
                dataId = 1L,
            ),
        )
        val row = onNodeWithTag("CtaListModel").fetchSemanticsNode()
        assertEquals(listOf("Download episode"), row.config[SemanticsProperties.Text].map { it.text })
        assertEquals(
            listOf("Download episode"),
            row.textNodes().map { it.config[SemanticsProperties.Text].single().text },
        )
    }
}
