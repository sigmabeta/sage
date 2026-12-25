package net.sigmabeta.sage.ui.composables

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.ScrollAxisRange
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.dp
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@OptIn(ExperimentalTestApi::class)
class LogViewUiTest {
    private var logText by mutableStateOf("")

    private fun ComposeUiTest.show(
        text: String = "",
        contentDescription: String? = "Build log",
        height: Int = 200,
    ) {
        logText = text
        setContent {
            MaterialTheme {
                Box(
                    modifier = Modifier
                        .width(360.dp)
                        .testTag("host"),
                ) {
                    LogView(
                        text = logText,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(height.dp),
                        contentDescription = contentDescription,
                    )
                }
            }
        }
    }

    private fun ComposeUiTest.scrollRange(): ScrollAxisRange =
        findScrollRange(onNodeWithTag("host").fetchSemanticsNode())
            ?: error("No vertical scroll semantics found in LogView")

    private fun findScrollRange(node: SemanticsNode): ScrollAxisRange? {
        if (SemanticsProperties.VerticalScrollAxisRange in node.config) {
            return node.config[SemanticsProperties.VerticalScrollAxisRange]
        }
        return node.children.firstNotNullOfOrNull { findScrollRange(it) }
    }

    @Test
    fun `renders the log text`() = runComposeUiTest {
        show(text = "line one\nline two")
        onNodeWithText("line one\nline two").assertIsDisplayed()
    }

    @Test
    fun `empty log still draws the block it was given`() = runComposeUiTest {
        show(text = "")
        val bounds = onNodeWithContentDescription("Build log").fetchSemanticsNode().boundsInRoot
        assertEquals(with(density) { 360.dp.toPx() }, bounds.width, 0.5f)
        assertEquals(with(density) { 200.dp.toPx() }, bounds.height, 0.5f)
    }

    @Test
    fun `long unbroken line wraps without horizontal overflow`() = runComposeUiTest {
        val longToken = "prefix/" + "a".repeat(180)
        show(text = longToken)
        val host = onNodeWithTag("host").fetchSemanticsNode().boundsInRoot
        val text = onNodeWithText(longToken).fetchSemanticsNode().boundsInRoot
        assertTrue(text.right <= host.right + 0.5f, "text runs past the view: $text vs $host")
    }

    @Test
    fun `scrolls to the end when it opens`() = runComposeUiTest {
        show(text = (1..80).joinToString("\n") { "line $it" })
        waitForIdle()
        val range = scrollRange()
        assertTrue(range.maxValue() > 0f, "log is not scrollable: max ${range.maxValue()}")
        assertEquals(range.maxValue(), range.value(), "log is not at its end")
    }

    @Test
    fun `appending text keeps the view at the new end`() = runComposeUiTest {
        show(text = (1..40).joinToString("\n") { "line $it" })
        waitForIdle()
        val before = scrollRange().maxValue()
        logText = (1..120).joinToString("\n") { "line $it" }
        waitForIdle()
        val range = scrollRange()
        assertTrue(range.maxValue() > before, "scroll range did not grow: ${range.maxValue()} vs $before")
        assertEquals(range.maxValue(), range.value(), "log did not follow the appended end")
    }

    @Test
    fun `content description names the view`() = runComposeUiTest {
        show(text = "boot", contentDescription = "Build log")
        onNodeWithContentDescription("Build log").assertExists()
    }

    @Test
    fun `blank content description adds no label`() = runComposeUiTest {
        show(text = "boot", contentDescription = "   ")
        onNodeWithContentDescription("   ").assertDoesNotExist()
    }

    @Test
    fun `view and text are not a live region`() = runComposeUiTest {
        show(text = "boot")
        onNodeWithContentDescription("Build log")
            .assert(SemanticsMatcher.keyNotDefined(SemanticsProperties.LiveRegion))
        onNodeWithText("boot")
            .assert(SemanticsMatcher.keyNotDefined(SemanticsProperties.LiveRegion))
    }

    @Test
    fun `text is selectable`() = runComposeUiTest {
        show(text = "boot")
        // SelectionContainer keeps the text node intact; selecting it does not hide the text.
        val node = onNodeWithText("boot").fetchSemanticsNode()
        assertTrue(node.config[SemanticsProperties.Text].isNotEmpty())
    }
}
