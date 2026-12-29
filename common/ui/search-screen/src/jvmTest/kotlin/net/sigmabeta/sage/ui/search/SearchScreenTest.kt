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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextInputSelection
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.withKeyDown
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.dp
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.launch
import net.sigmabeta.sage.appcomm.ActionSink
import net.sigmabeta.sage.components.ListModel
import net.sigmabeta.sage.ui.list.LocalListBottomInset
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

    /** Lets the field's AnimatedVisibility transitions finish before checking what is shown. */
    private fun ComposeUiTest.settleFieldAnimations() {
        waitForIdle()
        mainClock.advanceTimeBy(1_000)
        waitForIdle()
    }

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
            settleFieldAnimations()
            onNodeWithText("Search").assertDoesNotExist()
            onNodeWithContentDescription("Clear").assertIsDisplayed()
        }

    private fun ComposeUiTest.hintLayout(hint: String): TextLayoutResult {
        val results = mutableListOf<TextLayoutResult>()
        val action = onNodeWithText(hint).fetchSemanticsNode().config[SemanticsActions.GetTextLayoutResult].action
        assertTrue(action?.invoke(results) == true, "the hint reports its text layout")
        return results.single()
    }

    private fun ComposeUiTest.hostHeight(): Float = onNodeWithTag("host").fetchSemanticsNode().boundsInRoot.height

    @Test
    fun `a long hint stays on one line and does not make the field taller`() = runComposeUiTest {
        val short = "Search"
        val long = "Search by title, artist, album, year or anything else you can think of"
        var hint by mutableStateOf(long)
        setContent {
            MaterialTheme {
                Box(Modifier.width(360.dp).testTag("host")) {
                    SearchField("", hint, "Clear", "Back", {}, {}, {})
                }
            }
        }
        waitForIdle()
        val longLayout = hintLayout(long)
        assertEquals(1, longLayout.lineCount, "a long hint wraps")
        assertTrue(longLayout.isLineEllipsized(0), "a long hint is clipped, not ellipsized")
        val longHeight = hostHeight()

        hint = short
        waitForIdle()
        assertEquals(1, hintLayout(short).lineCount, "a short hint wraps")
        assertEquals(hostHeight(), longHeight, "a long hint makes the field taller")
    }

    @Test
    fun `a short hint is not ellipsized`() = runComposeUiTest {
        setContent {
            MaterialTheme {
                Box(Modifier.width(360.dp)) {
                    SearchField("", "Search", "Clear", "Back", {}, {}, {})
                }
            }
        }
        waitForIdle()
        val layout = hintLayout("Search")
        assertEquals(1, layout.lineCount, "a short hint wraps")
        assertTrue(!layout.isLineEllipsized(0), "a short hint is ellipsized")
    }

    // --- a host whose text lags behind the field ---------------------------------------------

    private fun ComposeUiTest.shown(): String =
        onNode(hasSetTextAction()).fetchSemanticsNode().config[SemanticsProperties.EditableText].text

    @Test
    fun `text inserted mid-string survives a host that answers two frames late`() = runComposeUiTest {
        var text by mutableStateOf("hello")
        setContent {
            val scope = rememberCoroutineScope()
            MaterialTheme {
                TestField(text) { typed ->
                    scope.launch {
                        repeat(2) { withFrameNanos { } }
                        text = typed
                    }
                }
            }
        }
        onNode(hasSetTextAction()).performTextInputSelection(TextRange(2))
        onNode(hasSetTextAction()).performTextInput("X")
        waitForIdle()
        assertEquals("heXllo", text)
        assertEquals("heXllo", shown())
        assertEquals(TextRange(3), selection())
    }

    @Test
    fun `two fast keystrokes survive echoes that arrive after both`() = runComposeUiTest {
        var text by mutableStateOf("hello")
        val typed = mutableListOf<String>()
        setContent { MaterialTheme { TestField(text) { typed += it } } }
        onNode(hasSetTextAction()).performTextInputSelection(TextRange(0))
        onNode(hasSetTextAction()).performTextInput("a")
        onNode(hasSetTextAction()).performTextInput("b")
        assertEquals(listOf("ahello", "abhello"), typed.toList())
        for (echo in typed.toList()) {
            text = echo
            waitForIdle()
            assertEquals("abhello", shown())
            assertEquals(TextRange(2), selection())
        }
        // and back in step: the next outside change is adopted
        text = "ahello"
        waitForIdle()
        assertEquals("ahello", shown())
        assertEquals(TextRange(6), selection())
    }

    @Test
    fun `an external clear while echoes are pending is adopted`() = runComposeUiTest {
        var text by mutableStateOf("hello")
        val typed = mutableListOf<String>()
        setContent { MaterialTheme { TestField(text) { typed += it } } }
        onNode(hasSetTextAction()).performTextInput("a")
        onNode(hasSetTextAction()).performTextInput("b")
        text = "helloa"
        waitForIdle()
        assertEquals("helloab", shown())
        text = ""
        waitForIdle()
        assertEquals("", shown())
        assertEquals(TextRange(0), selection())
    }

    @Test
    fun `an external query while echoes are pending is adopted with the cursor at its end`() = runComposeUiTest {
        var text by mutableStateOf("hello")
        setContent { MaterialTheme { TestField(text) } }
        onNode(hasSetTextAction()).performTextInputSelection(TextRange(0))
        onNode(hasSetTextAction()).performTextInput("a")
        text = "from history"
        waitForIdle()
        assertEquals("from history", shown())
        assertEquals(TextRange(12), selection())
    }

    @Test
    fun `a value typed twice is echoed in order without disturbing the field`() = runComposeUiTest {
        var text by mutableStateOf("")
        val typed = mutableListOf<String>()
        setContent { MaterialTheme { TestField(text) { typed += it } } }
        onNode(hasSetTextAction()).performTextInput("a")
        onNode(hasSetTextAction()).performTextInput("b")
        onNode(hasSetTextAction()).performTextReplacement("a")
        assertEquals(listOf("a", "ab", "a"), typed.toList())
        for (echo in typed.toList()) {
            text = echo
            waitForIdle()
            assertEquals("a", shown())
        }
    }

    @Test
    fun `an outside change to a value typed a while ago is adopted even if the host skipped its echo`() =
        runComposeUiTest {
            var text by mutableStateOf("")
            setContent { MaterialTheme { TestField(text) } }
            onNode(hasSetTextAction()).performTextInput("a")
            onNode(hasSetTextAction()).performTextInput("b")
            onNode(hasSetTextAction()).performTextReplacement("a")
            text = "a" // the host caught up at once
            waitForIdle()
            mainClock.advanceTimeBy(5_000)
            text = "ab"
            waitForIdle()
            assertEquals("ab", shown())
        }

    @Test
    fun `text typed after the clear button survives a host that clears late`() = runComposeUiTest {
        var text by mutableStateOf("abc")
        val typed = mutableListOf<String>()
        setContent {
            MaterialTheme {
                SearchField(text, "Search", "Clear", "Back", { typed += it }, { typed += "" }, {})
            }
        }
        onNodeWithContentDescription("Clear").performClick()
        onNode(hasSetTextAction()).performTextInput("x")
        assertEquals(listOf("", "x"), typed.toList())
        for (echo in typed.toList()) {
            text = echo
            waitForIdle()
            assertEquals("x", shown())
        }
    }

    @Test
    fun `a text set from outside, and the clear button, are not reported as typed`() = runComposeUiTest {
        var text by mutableStateOf("hello")
        val typed = mutableListOf<String>()
        setContent { MaterialTheme { TestField(text) { typed += it } } }
        text = "from history"
        waitForIdle()
        onNodeWithContentDescription("Clear").performClick()
        waitForIdle()
        assertEquals("", shown())
        assertEquals(emptyList(), typed.toList())
    }

    @Test
    fun `an undo is reported to the host, whose late answer leaves the field alone`() = runComposeUiTest {
        var text by mutableStateOf("hello")
        val typed = mutableListOf<String>()
        setContent { MaterialTheme { TestField(text) { typed += it } } }
        onNode(hasSetTextAction()).performTextInput("!")
        waitForIdle()
        val modifier = if (System.getProperty("os.name").orEmpty().startsWith("Mac")) Key.MetaLeft else Key.CtrlLeft
        onNode(hasSetTextAction()).performKeyInput { withKeyDown(modifier) { pressKey(Key.Z) } }
        waitForIdle()
        assertEquals("hello", shown())
        assertEquals(listOf("hello!", "hello"), typed.toList())
        for (echo in typed.toList()) {
            text = echo
            waitForIdle()
            assertEquals("hello", shown())
        }
    }

    @Test
    fun `an undo in the frame where the field leaves is still reported`() = runComposeUiTest {
        val typed = mutableListOf<String>()
        val undo = mutableListOf<KeyEvent>()
        var takeUndo = true
        var shown by mutableStateOf(true)
        var inFrame by mutableStateOf<(() -> Unit)?>(null)
        setContent {
            LaunchedEffect(inFrame) { inFrame?.let { work -> withFrameNanos { work() } } }
            // Takes the key event the test API makes, so the test can send it in a frame.
            Box(Modifier.onPreviewKeyEvent { event -> takeUndo.also { if (it) undo += event } }) {
                MaterialTheme { if (shown) TestField("hello") { typed += it } }
            }
        }
        onNode(hasSetTextAction()).performTextInput("!")
        waitForIdle()
        val modifier = if (System.getProperty("os.name").orEmpty().startsWith("Mac")) Key.MetaLeft else Key.CtrlLeft
        onNode(hasSetTextAction()).performKeyInput { withKeyDown(modifier) { pressKey(Key.Z) } }
        waitForIdle()
        takeUndo = false
        val root = onNode(hasSetTextAction()).fetchSemanticsNode().root!!
        inFrame = {
            assertTrue(root.sendKeyEvent(undo.single { it.key == Key.Z && it.type == KeyEventType.KeyDown }))
            shown = false
        }
        waitForIdle()
        assertEquals(listOf("hello!", "hello"), typed.toList())
    }

    @Test
    fun `the hint and the clear button follow what the field shows, not a lagging host`() = runComposeUiTest {
        setContent { MaterialTheme { TestField("") } }
        onNode(hasSetTextAction()).performTextInput("x")
        settleFieldAnimations()
        onNodeWithText("Search").assertDoesNotExist()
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
    fun `the grid's bottom content padding grows by LocalListBottomInset`() = runComposeUiTest {
        var inset by mutableStateOf(0.dp)
        setContent {
            MaterialTheme {
                CompositionLocalProvider(LocalListBottomInset provides inset) {
                    Box(Modifier.width(400.dp).height(400.dp)) {
                        SearchScreen(
                            listItems = rows(30), query = "abc", hint = "Search",
                            clearContentDescription = "Clear", backContentDescription = "Back",
                            onQueryChange = {}, onClear = {}, onBack = {}, actionSink = sink, itemContent = cell,
                        )
                    }
                }
            }
        }
        fun scrollToEnd() {
            repeat(10) { onNodeWithTag(SEARCH_GRID_TAG).performTouchInput { swipeUp() } }
            waitForIdle()
        }
        fun bottomGap(): Float {
            val grid = onNodeWithTag(SEARCH_GRID_TAG).fetchSemanticsNode().boundsInRoot
            val lastRow = onNodeWithTag("row-29").fetchSemanticsNode().boundsInRoot
            return grid.bottom - lastRow.bottom
        }
        scrollToEnd()
        val before = bottomGap()
        inset = 64.dp
        waitForIdle()
        scrollToEnd()
        val after = bottomGap()
        assertTrue(
            kotlin.math.abs(64 * density.density - (after - before)) <= 0.5f,
            "before=$before after=$after density=${density.density}",
        )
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
