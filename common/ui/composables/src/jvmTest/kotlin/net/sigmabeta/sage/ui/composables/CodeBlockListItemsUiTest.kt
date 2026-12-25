package net.sigmabeta.sage.ui.composables

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.dp
import net.sigmabeta.sage.appcomm.ActionSink
import net.sigmabeta.sage.appcomm.SageAction
import net.sigmabeta.sage.components.CodeBlockListModel
import net.sigmabeta.sage.components.ListModel
import net.sigmabeta.sage.ui.MapStringProvider
import net.sigmabeta.sage.ui.SageComponentStrings
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@OptIn(ExperimentalTestApi::class)
class CodeBlockListItemsUiTest {
    private val rowPadding = PaddingValues(horizontal = 16.dp)
    private val sent = mutableListOf<SageAction>()
    private var models by mutableStateOf(emptyList<ListModel>())

    @Composable
    private fun TestTheme(renderers: SageRenderers = SageRenderers(), content: @Composable () -> Unit) {
        MaterialTheme {
            ProvideSageRenderers(
                stringProvider = MapStringProvider(SageComponentStrings.english) { it.toString() },
                renderers = renderers,
                content = content,
            )
        }
    }

    private fun ComposeUiTest.show(
        vararg initial: ListModel,
        renderer: SageRenderers = SageRenderers(),
    ) {
        models = initial.toList()
        setContent {
            TestTheme(renderer) {
                Column(
                    modifier = Modifier
                        .width(360.dp)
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

    private fun ComposeUiTest.heightOf(rowId: Long): Int =
        onNodeWithTag("row-$rowId").fetchSemanticsNode().size.height

    @Test
    fun `renders label above the text and sends no actions on click`() = runComposeUiTest {
        show(
            CodeBlockListModel(
                text = "sudo dnf install git",
                dataId = 1L,
                label = "Action for you to take:",
            ),
        )
        onNodeWithTag("CodeBlockListModel").assertExists()
        onNodeWithText("Action for you to take:").assertIsDisplayed()
        onNodeWithText("sudo dnf install git").assertIsDisplayed().performClick()
        assertTrue(sent.isEmpty(), "Sent actions: $sent")
    }

    @Test
    fun `blank label renders no label node`() = runComposeUiTest {
        show(
            CodeBlockListModel(text = "ls -la", dataId = 1L, label = "   "),
            CodeBlockListModel(text = "pwd", dataId = 2L),
        )
        onNodeWithText("   ").assertDoesNotExist()
        assertEquals(heightOf(1L), heightOf(2L))
    }

    @Test
    fun `label sits above the code block`() = runComposeUiTest {
        show(
            CodeBlockListModel(text = "git status", dataId = 1L, label = "Run"),
        )
        val labelBottom = onNodeWithText("Run").fetchSemanticsNode().boundsInRoot.bottom
        val textTop = onNodeWithText("git status").fetchSemanticsNode().boundsInRoot.top
        assertTrue(textTop > labelBottom, "text top $textTop vs label bottom $labelBottom")
    }

    @Test
    fun `long unbroken command wraps without horizontal overflow`() = runComposeUiTest {
        val longToken = "prefix/" + "a".repeat(180)
        show(
            CodeBlockListModel(text = "ls", dataId = 1L),
            CodeBlockListModel(text = longToken, dataId = 2L),
        )
        val shortHeight = heightOf(1L)
        val longHeight = heightOf(2L)
        assertTrue(longHeight > shortHeight, "long token $longHeight vs short $shortHeight")
        val bounds = onNodeWithText(longToken).fetchSemanticsNode().boundsInRoot
        val row = onNodeWithTag("row-2").fetchSemanticsNode().boundsInRoot
        assertTrue(bounds.right <= row.right + 0.5f, "text runs past the row: $bounds vs $row")
    }

    @Test
    fun `keeps line breaks in multi line text`() = runComposeUiTest {
        show(
            CodeBlockListModel(text = "git fetch origin main", dataId = 1L),
            CodeBlockListModel(text = "git fetch origin main\ngit checkout origin/main", dataId = 2L),
        )
        assertTrue(heightOf(2L) > heightOf(1L), "multi-line ${heightOf(2L)} vs single ${heightOf(1L)}")
    }

    @Test
    fun `contentFor can replace the code block row`() = runComposeUiTest {
        val renderers = SageRenderers(
            contentFor = { model ->
                if (model is CodeBlockListModel) {
                    { _, _, _, _, _ -> Text(text = "Replaced row") }
                } else {
                    null
                }
            },
        )
        show(CodeBlockListModel(text = "ls", dataId = 1L), renderer = renderers)
        onNodeWithText("Replaced row").assertExists()
        onNodeWithText("ls").assertDoesNotExist()
    }
}
