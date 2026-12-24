package net.sigmabeta.sage.ui.composables

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsNotFocused
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextInputSelection
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.test.withKeyDown
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import net.sigmabeta.sage.appcomm.ActionSink
import net.sigmabeta.sage.appcomm.SageAction
import net.sigmabeta.sage.components.ButtonEmphasis
import net.sigmabeta.sage.components.ButtonListModel
import net.sigmabeta.sage.components.FormMessageListModel
import net.sigmabeta.sage.components.FormMessageTone
import net.sigmabeta.sage.components.ListModel
import net.sigmabeta.sage.components.TextFieldListModel
import net.sigmabeta.sage.ui.MapStringProvider
import net.sigmabeta.sage.ui.SageComponentStrings
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@OptIn(ExperimentalTestApi::class)
class FormListItemsUiTest {
    private val rowPadding = PaddingValues(horizontal = 16.dp)
    private val sent = mutableListOf<SageAction>()
    private var models by mutableStateOf(emptyList<ListModel>())

    /** While set, takes the next press of Z instead of the field. */
    private var takeUndo: ((KeyEvent) -> Unit)? = null

    /** Runs once, in the next frame. */
    private var inFrame by mutableStateOf<(() -> Unit)?>(null)

    private data object Continue : SageAction()
    private data object UseAnotherAccount : SageAction()

    @Composable
    private fun TestTheme(renderers: SageRenderers = SageRenderers(), content: @Composable () -> Unit) {
        MaterialTheme {
            ProvideSageRenderers(
                stringProvider = MapStringProvider(SageComponentStrings.english) { it.toString() },
                renderers = renderers,
            ) {
                LaunchedEffect(inFrame) { inFrame?.let { work -> withFrameNanos { work() } } }
                Box(
                    Modifier.onPreviewKeyEvent { event ->
                        val take = takeUndo.takeIf { event.type == KeyEventType.KeyDown && event.key == Key.Z }
                        take?.invoke(event)
                        take != null
                    },
                ) {
                    content()
                }
            }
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

    private fun ComposeUiTest.editableText(): String =
        onNode(hasSetTextAction()).fetchSemanticsNode().config[SemanticsProperties.EditableText].text

    private fun ComposeUiTest.selection(): TextRange =
        onNode(hasSetTextAction()).fetchSemanticsNode().config[SemanticsProperties.TextSelectionRange]

    private fun ComposeUiTest.heightOf(rowId: Long): Int =
        onNodeWithTag("row-$rowId").fetchSemanticsNode().size.height

    @Composable
    private fun LegacyField(text: String, label: String) {
        OutlinedTextField(
            value = text,
            onValueChange = {},
            label = { Text(text = label) },
            singleLine = true,
            keyboardOptions = KeyboardOptions(
                keyboardType = KeyboardType.Text,
                autoCorrectEnabled = false,
                imeAction = ImeAction.Next,
            ),
            modifier = Modifier
                .fillMaxWidth()
                .padding(rowPadding)
                .padding(vertical = 8.dp),
        )
    }

    @Test
    fun `typing sends text field changed once per change`() = runComposeUiTest {
        show(TextFieldListModel(id = 7L, label = "Username", text = ""))
        onNode(hasSetTextAction()).performTextInput("a")
        waitForIdle()
        onNode(hasSetTextAction()).performTextInput("b")
        waitForIdle()
        assertEquals(
            listOf<SageAction>(
                SageAction.TextFieldChanged(7L, "a"),
                SageAction.TextFieldChanged(7L, "ab"),
            ),
            sent,
        )
        assertEquals("ab", editableText())
        onNode(hasSetTextAction()).performTextInputSelection(TextRange(0))
        waitForIdle()
        assertEquals(2, sent.size)
    }

    @Test
    fun `text seeds field and a new reset key replaces typed text`() = runComposeUiTest {
        val initial = TextFieldListModel(id = 1L, label = "Username", text = "seed")
        show(initial)
        assertEquals("seed", editableText())
        assertEquals(TextRange(4), selection())
        onNode(hasSetTextAction()).performTextInput("X")
        waitForIdle()
        assertEquals("seedX", editableText())
        models = listOf(initial.copy(text = "ignored"))
        waitForIdle()
        assertEquals("seedX", editableText())
        models = listOf(initial.copy(text = "replaced", resetKey = 1))
        waitForIdle()
        assertEquals("replaced", editableText())
        assertEquals(TextRange(8), selection())
    }

    @Test
    fun `resetting a focused field reports nothing and keeps the focus`() = runComposeUiTest {
        val initial = TextFieldListModel(id = 1L, label = "Username", text = "seed")
        show(initial)
        onNode(hasSetTextAction()).performTextInput("X")
        waitForIdle()
        sent.clear()
        models = listOf(initial.copy(text = "replaced", resetKey = 1))
        waitForIdle()
        assertTrue(sent.isEmpty(), "Sent actions: $sent")
        onNode(hasSetTextAction()).assertIsFocused()
        onNode(hasSetTextAction()).performTextInput("!")
        waitForIdle()
        assertEquals(listOf<SageAction>(SageAction.TextFieldChanged(1L, "replaced!")), sent)
    }

    @Test
    fun `a row that becomes another field shows and reports that one's text`() = runComposeUiTest {
        show(TextFieldListModel(id = 1L, label = "Username", text = "first"))
        onNode(hasSetTextAction()).performTextInput("X")
        waitForIdle()
        sent.clear()
        models = listOf(TextFieldListModel(id = 2L, label = "Server", text = "second"))
        waitForIdle()
        assertEquals("second", editableText())
        onNode(hasSetTextAction()).performTextInput("!")
        waitForIdle()
        assertEquals(listOf<SageAction>(SageAction.TextFieldChanged(2L, "second!")), sent)
    }

    @Test
    fun `text typed just before done is reported before it`() = runComposeUiTest {
        show(TextFieldListModel(id = 3L, label = "Username", text = "", submitOnDone = true))
        onNode(hasSetTextAction()).requestFocus()
        // Without the waits, no coroutine or recomposition runs between the two.
        runWithoutImplicitWait {
            onNode(hasSetTextAction()).performTextInput("demo")
            onNode(hasSetTextAction()).performImeAction()
        }
        assertEquals(
            listOf<SageAction>(SageAction.TextFieldChanged(3L, "demo"), SageAction.TextFieldDone(3L)),
            sent,
        )
    }

    /**
     * Undoes and calls [next] in one block on the UI thread, so no coroutine runs between them. The test API's key
     * input lets some run, so this takes the key event it makes before the field sees it, and sends that itself.
     */
    private fun ComposeUiTest.undoAnd(next: () -> Unit) {
        val undo = takeUndo()
        runOnUiThread {
            undo()
            next()
        }
    }

    /** As [undoAnd], in a frame callback. The same frame goes on to recompose before any coroutine runs. */
    private fun ComposeUiTest.undoInFrameAnd(next: () -> Unit) {
        val undo = takeUndo()
        inFrame = {
            undo()
            next()
        }
    }

    /** Has the test API make an undo key event, takes it before the field sees it, and returns how to send it. */
    private fun ComposeUiTest.takeUndo(): () -> Unit {
        val root = onNode(hasSetTextAction()).fetchSemanticsNode().root!!
        val undo = mutableListOf<KeyEvent>()
        takeUndo = { undo += it }
        onNode(hasSetTextAction()).performKeyInput { withKeyDown(UNDO_MODIFIER) { pressKey(Key.Z) } }
        waitForIdle()
        takeUndo = null
        return { assertTrue(root.sendKeyEvent(undo.single())) }
    }

    private fun ComposeUiTest.assertUndoIsReportedForTheOldField(
        key: ((ListModel) -> Any)?,
        undoWith: ComposeUiTest.(() -> Unit) -> Unit = { undoAnd(it) },
    ) {
        models = listOf(TextFieldListModel(id = 1L, label = "Username", text = "first"))
        setContent {
            TestTheme {
                LazyColumn {
                    items(models, key) { model ->
                        model.Content(ActionSink { sent += it }, debug = false, mod = Modifier, pad = rowPadding)
                    }
                }
            }
        }
        onNode(hasSetTextAction()).performTextInput("X")
        waitForIdle()
        sent.clear()
        undoWith { models = listOf(TextFieldListModel(id = 2L, label = "Server", text = "second")) }
        waitForIdle()
        assertEquals("second", editableText())
        assertEquals(listOf<SageAction>(SageAction.TextFieldChanged(1L, "first")), sent)

        onNode(hasSetTextAction()).performTextInput("!")
        waitForIdle()
        assertEquals(SageAction.TextFieldChanged(2L, "second!"), sent.last())
    }

    @Test
    fun `an undo just before a list row becomes another field is reported for the old one`() = runComposeUiTest {
        assertUndoIsReportedForTheOldField(key = null)
    }

    @Test
    fun `an undo just before a list row is replaced by another is reported for the old one`() = runComposeUiTest {
        assertUndoIsReportedForTheOldField(key = { it.dataId })
    }

    @Test
    fun `an undo in the frame where a list row becomes another field is reported`() = runComposeUiTest {
        assertUndoIsReportedForTheOldField(key = null) { undoInFrameAnd(it) }
    }

    @Test
    fun `an undo in the frame where a list row is replaced by another is reported`() = runComposeUiTest {
        assertUndoIsReportedForTheOldField(key = { it.dataId }) { undoInFrameAnd(it) }
    }

    @Test
    fun `an undo in the frame where the app resets the text is not reported`() = runComposeUiTest {
        val initial = TextFieldListModel(id = 1L, label = "Username", text = "seed")
        show(initial)
        onNode(hasSetTextAction()).performTextInput("X")
        waitForIdle()
        sent.clear()
        undoInFrameAnd { models = listOf(initial.copy(text = "replaced", resetKey = 1)) }
        waitForIdle()
        assertEquals("replaced", editableText())
        assertTrue(sent.isEmpty(), "Sent actions: $sent")

        onNode(hasSetTextAction()).performTextInput("!")
        waitForIdle()
        undoInFrameAnd { models = emptyList() }
        waitForIdle()
        assertEquals(
            listOf<SageAction>(
                SageAction.TextFieldChanged(1L, "replaced!"),
                SageAction.TextFieldChanged(1L, "replaced"),
            ),
            sent,
        )
    }

    @Test
    fun `an undo is reported, and before done`() = runComposeUiTest {
        show(TextFieldListModel(id = 3L, label = "Username", text = "seed", submitOnDone = true))
        onNode(hasSetTextAction()).performTextInput("X")
        waitForIdle()
        sent.clear()
        onNode(hasSetTextAction()).performKeyInput { withKeyDown(UNDO_MODIFIER) { pressKey(Key.Z) } }
        waitForIdle()
        assertEquals("seed", editableText())
        assertEquals(listOf<SageAction>(SageAction.TextFieldChanged(3L, "seed")), sent)

        onNode(hasSetTextAction()).performTextInput("Y")
        waitForIdle()
        sent.clear()
        val done = onNode(hasSetTextAction()).fetchSemanticsNode().config[SemanticsActions.OnImeAction].action!!
        undoAnd { assertTrue(done()) }
        assertEquals(
            listOf<SageAction>(SageAction.TextFieldChanged(3L, "seed"), SageAction.TextFieldDone(3L)),
            sent,
        )
    }

    @Test
    fun `done field sends text field done on the ime action`() = runComposeUiTest {
        show(TextFieldListModel(id = 3L, label = "Username", text = "", submitOnDone = true))
        onNode(hasSetTextAction()).performTextInput("demo")
        waitForIdle()
        sent.clear()
        onNode(hasSetTextAction()).performImeAction()
        waitForIdle()
        assertEquals(listOf<SageAction>(SageAction.TextFieldDone(3L)), sent)
    }

    @Test
    fun `next field sends nothing and moves focus to the following field`() = runComposeUiTest {
        show(
            TextFieldListModel(id = 1L, label = "Username", text = ""),
            TextFieldListModel(id = 2L, label = "Password", text = ""),
        )
        onAllNodes(hasSetTextAction())[0].performTextInput("demo")
        waitForIdle()
        onAllNodes(hasSetTextAction())[0].assertIsFocused()
        sent.clear()
        onAllNodes(hasSetTextAction())[0].performImeAction()
        waitForIdle()
        assertTrue(sent.isEmpty(), "Sent actions: $sent")
        onAllNodes(hasSetTextAction())[1].assertIsFocused()
        onAllNodes(hasSetTextAction())[0].assertIsNotFocused()
    }

    @Test
    fun `masked field marks password semantics and hides its characters`() = runComposeUiTest {
        show(TextFieldListModel(id = 1L, label = "Password", text = "secret", masked = true))
        onNode(hasSetTextAction())
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.Password, Unit))
        val shown = editableText()
        assertEquals("••••••", shown)
        assertTrue(!shown.contains("secret"))
    }

    @Test
    fun `typing in a masked field reports the text and shows no character of it`() = runComposeUiTest {
        show(TextFieldListModel(id = 1L, label = "Password", text = "", masked = true))
        onNode(hasSetTextAction()).performTextInput("s")
        waitForIdle()
        assertEquals("•", editableText())
        onNode(hasSetTextAction()).performTextInput("e")
        waitForIdle()
        assertEquals("••", editableText())
        assertEquals(
            listOf<SageAction>(SageAction.TextFieldChanged(1L, "s"), SageAction.TextFieldChanged(1L, "se")),
            sent,
        )
    }

    @Test
    fun `showing and masking the text keeps it, the cursor and the focus`() = runComposeUiTest {
        val masked = TextFieldListModel(id = 1L, label = "Password", text = "", masked = true)
        show(masked)
        onNode(hasSetTextAction()).performTextInput("secret")
        onNode(hasSetTextAction()).performTextInputSelection(TextRange(2))
        waitForIdle()
        sent.clear()
        listOf(false to "secret", true to "••••••").forEach { (isMasked, shown) ->
            models = listOf(masked.copy(masked = isMasked))
            waitForIdle()
            assertEquals(shown, editableText())
            assertEquals(TextRange(2), selection())
            onNode(hasSetTextAction()).assertIsFocused()
        }
        assertTrue(sent.isEmpty(), "Sent actions: $sent")
    }

    @Test
    fun `disabled field is not enabled and takes no input`() = runComposeUiTest {
        show(TextFieldListModel(id = 1L, label = "Username", text = "demo", enabled = false))
        onNodeWithTag("TextFieldListModel").assertIsNotEnabled()
        onAllNodes(hasSetTextAction()).assertCountEquals(0)
    }

    @Test
    fun `default field has no extra nodes and matches the legacy height`() = runComposeUiTest {
        setContent {
            TestTheme {
                Column(
                    modifier = Modifier
                        .width(360.dp)
                        .background(MaterialTheme.colorScheme.background),
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("new"),
                    ) {
                        TextFieldListModel(
                            id = 1L,
                            label = "Username",
                            text = "demo",
                            placeholder = "   ",
                            supportingText = "   ",
                        ).Content(
                            sink = ActionSink { sent += it },
                            debug = false,
                            mod = Modifier,
                            pad = rowPadding,
                        )
                    }
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("legacy"),
                    ) {
                        LegacyField(text = "demo", label = "Username")
                    }
                }
            }
        }
        waitForIdle()
        onNodeWithText("   ").assertDoesNotExist()
        val newHeight = onNodeWithTag("new").fetchSemanticsNode().size.height
        val legacyHeight = onNodeWithTag("legacy").fetchSemanticsNode().size.height
        assertTrue(newHeight > 0, "new row has no height")
        assertEquals(legacyHeight, newHeight)
    }

    @Test
    fun `blank placeholder has no placeholder node when focused and empty`() = runComposeUiTest {
        show(TextFieldListModel(id = 1L, label = "Username", text = "", placeholder = "   "))
        onNode(hasSetTextAction()).performClick()
        waitForIdle()
        onNode(hasSetTextAction()).assertIsFocused()
        onNodeWithText("   ").assertDoesNotExist()
    }

    @Test
    fun `supporting text shows in every focus state and makes the row taller`() = runComposeUiTest {
        show(
            TextFieldListModel(id = 1L, label = "Username", text = "", supportingText = "Helper text"),
            TextFieldListModel(id = 2L, label = "Password", text = ""),
        )
        onNodeWithText("Helper text").assertExists()
        val tall = heightOf(1L)
        val short = heightOf(2L)
        assertTrue(tall > short, "with supporting text $tall vs without $short")
        onAllNodes(hasSetTextAction())[0].performClick()
        waitForIdle()
        onNodeWithText("Helper text").assertExists()
        onAllNodes(hasSetTextAction())[0].performTextInput("demo")
        waitForIdle()
        onNodeWithText("Helper text").assertExists()
    }

    @Test
    fun `long supporting text wraps and grows the row`() = runComposeUiTest {
        show(
            TextFieldListModel(
                id = 1L,
                label = "Server",
                text = "https://example.org",
                supportingText = "Short note.",
            ),
            TextFieldListModel(
                id = 2L,
                label = "Server",
                text = "https://example.org",
                supportingText = "A much longer note that needs to wrap across several lines when " +
                    "the row is only this wide so the field keeps growing with every line it needs to show.",
            ),
        )
        val short = heightOf(1L)
        val long = heightOf(2L)
        assertTrue(long > short, "long supporting text $long vs short $short")
    }

    @Test
    fun `placeholder shows only while focused and empty`() = runComposeUiTest {
        show(
            TextFieldListModel(
                id = 1L,
                label = "Server address",
                text = "",
                placeholder = "https://example.org",
            ),
            TextFieldListModel(
                id = 2L,
                label = "Display name",
                text = "demo",
                placeholder = "Your name",
            ),
        )
        onNodeWithText("https://example.org").assertDoesNotExist()
        onNodeWithText("Your name").assertDoesNotExist()
        onAllNodes(hasSetTextAction())[0].performClick()
        waitForIdle()
        onAllNodes(hasSetTextAction())[0].assertIsFocused()
        onNodeWithText("https://example.org").assertExists()
        onNodeWithText("Your name").assertDoesNotExist()
        onAllNodes(hasSetTextAction())[0].performTextInput("h")
        waitForIdle()
        onNodeWithText("https://example.org").assertDoesNotExist()
        onAllNodes(hasSetTextAction())[1].performClick()
        waitForIdle()
        onNodeWithText("Your name").assertDoesNotExist()
    }

    @Test
    fun `error field is invalid and error supporting text is a polite live region`() = runComposeUiTest {
        show(
            TextFieldListModel(
                id = 1L,
                label = "Password",
                text = "demo",
                supportingText = "Use at least 8 characters.",
                isError = true,
            ),
            TextFieldListModel(
                id = 2L,
                label = "Username",
                text = "demo",
                supportingText = "Helper text.",
            ),
        )
        onAllNodesWithTag("TextFieldListModel")[0]
            .assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.Error))
        onAllNodesWithTag("TextFieldListModel")[1]
            .assert(SemanticsMatcher.keyNotDefined(SemanticsProperties.Error))
        onNodeWithText("Use at least 8 characters.")
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.LiveRegion, LiveRegionMode.Polite))
        onNodeWithText("Helper text.")
            .assert(SemanticsMatcher.keyNotDefined(SemanticsProperties.LiveRegion))
    }

    @Test
    fun `changing error and supporting text while typing keeps text cursor and focus`() = runComposeUiTest {
        val initial = TextFieldListModel(id = 1L, label = "Username", text = "")
        show(initial)
        onNode(hasSetTextAction()).performTextInput("demo")
        waitForIdle()
        onNode(hasSetTextAction()).performTextInputSelection(TextRange(2))
        waitForIdle()
        models = listOf(initial.copy(isError = true, supportingText = "Already taken."))
        waitForIdle()
        onNodeWithText("Already taken.").assertExists()
        onNode(hasSetTextAction()).assertIsFocused()
        assertEquals("demo", editableText())
        assertEquals(TextRange(2), selection())
        models = listOf(initial.copy(isError = false, supportingText = "Available."))
        waitForIdle()
        onNodeWithText("Available.").assertExists()
        onNode(hasSetTextAction()).assertIsFocused()
        assertEquals("demo", editableText())
        assertEquals(TextRange(2), selection())
    }

    @Test
    fun `disabled error field is not enabled and still shows its supporting text`() = runComposeUiTest {
        show(
            TextFieldListModel(
                id = 1L,
                label = "Username",
                text = "demo",
                enabled = false,
                supportingText = "Use at least 8 characters.",
                isError = true,
            ),
        )
        onNodeWithTag("TextFieldListModel").assertIsNotEnabled()
        onNodeWithText("Use at least 8 characters.").assertExists()
    }

    @Test
    fun `enabled buttons send their click actions in both emphases`() = runComposeUiTest {
        show(
            ButtonListModel(label = "Continue", clickAction = Continue, dataId = 1L),
            ButtonListModel(
                label = "Use another account",
                clickAction = UseAnotherAccount,
                dataId = 2L,
                emphasis = ButtonEmphasis.SECONDARY,
            ),
        )
        onNodeWithText("Continue").performClick()
        assertEquals(listOf<SageAction>(Continue), sent)
        onNodeWithText("Use another account").performClick()
        assertEquals(listOf<SageAction>(Continue, UseAnotherAccount), sent)
    }

    @Test
    fun `disabled button sends nothing`() = runComposeUiTest {
        show(
            ButtonListModel(label = "Continue", clickAction = Continue, enabled = false, dataId = 3L),
            ButtonListModel(
                label = "Use another account",
                clickAction = UseAnotherAccount,
                enabled = false,
                dataId = 4L,
                emphasis = ButtonEmphasis.SECONDARY,
            ),
        )
        onNodeWithText("Continue").assertIsNotEnabled().performClick()
        onNodeWithText("Use another account").assertIsNotEnabled().performClick()
        assertTrue(sent.isEmpty(), "Sent actions: $sent")
    }

    @Test
    fun `messages render every tone with heading and live region semantics`() = runComposeUiTest {
        show(
            FormMessageListModel(text = "Account", tone = FormMessageTone.HEADING, dataId = 1L),
            FormMessageListModel(text = "Hint text", tone = FormMessageTone.INFO, dataId = 2L),
            FormMessageListModel(
                text = "Incorrect username or password.",
                tone = FormMessageTone.ERROR,
                dataId = 3L,
            ),
        )
        onNodeWithText("Account")
            .assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading))
        onNodeWithText("Hint text")
            .assert(SemanticsMatcher.keyNotDefined(SemanticsProperties.Heading))
        onNodeWithText("Hint text")
            .assert(SemanticsMatcher.keyNotDefined(SemanticsProperties.LiveRegion))
        onNodeWithText("Incorrect username or password.")
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.LiveRegion, LiveRegionMode.Polite))
    }

    @Test
    fun `each form row carries its model type test tag`() = runComposeUiTest {
        show(
            TextFieldListModel(id = 1L, label = "Username", text = ""),
            ButtonListModel(label = "Continue", clickAction = Continue, dataId = 2L),
            FormMessageListModel(text = "Hint text", dataId = 3L),
        )
        onNodeWithTag("TextFieldListModel").assertExists()
        onNodeWithTag("ButtonListModel").assertExists()
        onNodeWithTag("FormMessageListModel").assertExists()
    }

    @Test
    fun `contentFor can still replace a form row`() = runComposeUiTest {
        val renderers = SageRenderers(
            contentFor = { model ->
                if (model is TextFieldListModel) {
                    { _, _, _, _, _ -> Text(text = "Replaced row") }
                } else {
                    null
                }
            },
        )
        show(TextFieldListModel(id = 1L, label = "Username", text = ""), renderer = renderers)
        onNodeWithText("Replaced row").assertExists()
        onNodeWithText("Username").assertDoesNotExist()
    }

    private companion object {
        val IS_MAC = System.getProperty("os.name").orEmpty().startsWith("Mac")
        val UNDO_MODIFIER = if (IS_MAC) Key.MetaLeft else Key.CtrlLeft
    }
}
