package net.sigmabeta.sage.ui.search

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.unit.dp
import kotlinx.collections.immutable.toImmutableList
import net.sigmabeta.sage.appcomm.ActionSink
import net.sigmabeta.sage.components.ListModel
import net.sigmabeta.sage.ui.list.LocalListSideInsets
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@OptIn(ExperimentalTestApi::class, ExperimentalComposeUiApi::class)
class SearchScreenTest {
    private class Row(override val dataId: Long) : ListModel() {
        override val columns = -1
    }

    private val sink = ActionSink { }
    private val cell: @Composable (ListModel, ActionSink, Boolean, Modifier, PaddingValues) -> Unit =
        { model, _, _, mod, _ ->
            Box(mod.fillMaxWidth().height(40.dp).testTag("row-${model.dataId}"))
        }

    private fun rows(count: Int) = (0L until count).map { Row(it) }.toImmutableList()

    private fun ComposeUiTest.selection(): TextRange =
        onNode(hasSetTextAction()).fetchSemanticsNode().config[SemanticsProperties.TextSelectionRange]

    @Composable
    private fun TestField(text: String, onValueChange: (String) -> Unit = {}) = SearchField(
        text = text,
        hint = "Search",
        clearContentDescription = "Clear",
        backContentDescription = "Back",
        onValueChange = onValueChange,
        onClear = {},
        onBack = {},
    )

    // --- field --------------------------------------------------------------------------

    @Test
    fun `an existing query opens with the cursor at its end`() = runComposeUiTest {
        setContent { MaterialTheme { TestField("hello") } }
        assertEquals(TextRange(5), selection())
    }

    @Test
    fun `text set from outside moves the cursor to its end`() = runComposeUiTest {
        var text by mutableStateOf("hello")
        setContent { MaterialTheme { TestField(text) } }
        text = "refilled"
        waitForIdle()
        assertEquals(TextRange(8), selection())
    }

    @Test
    fun `typing reports the new text and keeps the cursor after it`() = runComposeUiTest {
        var text by mutableStateOf("hello")
        setContent { MaterialTheme { TestField(text) { text = it } } }
        onNode(hasSetTextAction()).performTextInput("!")
        waitForIdle()
        assertEquals("hello!", text)
        assertEquals(TextRange(6), selection())
    }

    @Test
    fun `the icons are labelled and call back`() = runComposeUiTest {
        var cleared = 0
        var backed = 0
        setContent {
            MaterialTheme {
                SearchField("abc", "Search", "Clear it", "Go back", {}, { cleared++ }, { backed++ })
            }
        }
        onNodeWithContentDescription("Go back").performClick()
        onNodeWithContentDescription("Clear it").performClick()
        assertEquals(1, backed)
        assertEquals(1, cleared)
    }

    @Test
    fun `the hint shows only while the field is empty, and the clear button only while it is not`() =
        runComposeUiTest {
            var text by mutableStateOf("")
            setContent { MaterialTheme { TestField(text) } }
            onNodeWithText("Search").assertIsDisplayed()
            onNodeWithContentDescription("Clear").assertDoesNotExist()
            text = "abc"
            waitForIdle()
            onNodeWithContentDescription("Clear").assertIsDisplayed()
        }

    // --- screen -------------------------------------------------------------------------

    private fun ComposeUiTest.render(
        query: String = "abc",
        count: Int = 3,
        content: @Composable (@Composable () -> Unit) -> Unit = { it() },
    ) =
        setContent {
            MaterialTheme {
                content {
                    Box(Modifier.width(400.dp).height(800.dp)) {
                        SearchScreen(
                            listItems = rows(count),
                            query = query,
                            hint = "Search",
                            clearContentDescription = "Clear",
                            backContentDescription = "Back",
                            onQueryChange = {},
                            onClear = {},
                            onBack = {},
                            actionSink = sink,
                            itemContent = cell,
                        )
                    }
                }
            }
        }

    @Test
    fun `side insets keep the rows and the field clear of a side cutout`() = runComposeUiTest {
        render { inner ->
            CompositionLocalProvider(LocalListSideInsets provides WindowInsets(left = 40.dp, right = 24.dp)) { inner() }
        }
                val dp = density.density
        val row = onNodeWithTag("row-0").fetchSemanticsNode().boundsInRoot
        val field = onNode(hasSetTextAction()).fetchSemanticsNode().boundsInRoot
        val grid = onNodeWithTag(SEARCH_GRID_TAG).fetchSemanticsNode().boundsInRoot
        // 16 dp margin plus the inset on each side.
        assertEquals(56 * dp, row.left - grid.left, 0.5f)
        assertEquals(40 * dp, grid.right - row.right, 0.5f)
        assertTrue(field.left >= 40 * dp, "the field starts after the left inset: ${field.left}")
        assertTrue(field.right <= grid.right - 24 * dp, "the field ends before the right inset: ${field.right}")
    }

    @Test
    fun `without side insets the rows keep only the 16 dp margin`() = runComposeUiTest {
        render()
                val dp = density.density
        val row = onNodeWithTag("row-0").fetchSemanticsNode().boundsInRoot
        assertEquals(16 * dp, row.left, 0.5f)
    }

    @Test
    fun `the grid returns to the top when the query changes`() = runComposeUiTest {
        var query by mutableStateOf("abc")
        setContent {
            MaterialTheme {
                Box(Modifier.width(400.dp).height(400.dp)) {
                    SearchScreen(
                        listItems = rows(60), query = query, hint = "Search",
                        clearContentDescription = "Clear", backContentDescription = "Back",
                        onQueryChange = {}, onClear = {}, onBack = {}, actionSink = sink, itemContent = cell,
                    )
                }
            }
        }
        onNodeWithTag(SEARCH_GRID_TAG).performScrollToIndex(40)
        waitForIdle()
        onNodeWithTag("row-0").assertDoesNotExist()
        query = "abcd"
        waitForIdle()
        onNodeWithTag("row-0").assertIsDisplayed()
    }

    // --- scrim --------------------------------------------------------------------------

    private fun ComposeUiTest.scrimTopColor(scheme: androidx.compose.material3.ColorScheme): Color {
        setContent {
            MaterialTheme(colorScheme = scheme) {
                Box(Modifier.width(100.dp).height(100.dp)) { SearchScrim(Modifier.fillMaxWidth().height(100.dp)) }
            }
        }
        val image = onNodeWithTag(SEARCH_SCRIM_TAG).captureToImage().toPixelMap()
        return image[image.width / 2, 0]
    }

    @Test
    fun `a dark theme gets the dark scrim whatever the system setting is`() = runComposeUiTest {
        val top = scrimTopColor(darkColorScheme(background = Color(0xFF101010)))
        assertTrue(top.red < 0.5f && top.green < 0.5f && top.blue < 0.5f, "dark scrim, got $top")
    }

    @Test
    fun `a light theme gets the light scrim whatever the system setting is`() = runComposeUiTest {
        val top = scrimTopColor(lightColorScheme(background = Color(0xFFFAFAFA)))
        assertTrue(top.red > 0.5f && top.green > 0.5f && top.blue > 0.5f, "light scrim, got $top")
    }
}
