package net.sigmabeta.sage.ui.composables

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.unit.dp
import net.sigmabeta.sage.appcomm.ActionSink
import net.sigmabeta.sage.appcomm.SageAction
import net.sigmabeta.sage.components.EditTextListModel
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@OptIn(ExperimentalTestApi::class)
class EditTextListItemUiTest {
    private val sent = mutableListOf<SageAction>()

    private fun ComposeUiTest.show(model: EditTextListModel) = setContent {
        MaterialTheme { EditTextListItem(model, ActionSink { sent += it }, Modifier, PaddingValues(0.dp)) }
    }

    private fun ComposeUiTest.field() = onNode(hasSetTextAction())

    @Test
    fun `the field takes the focus with the cursor after the initial text`() = runComposeUiTest {
        show(EditTextListModel(id = 1L, hint = "Name", initialText = "Old", autoFocus = true))
        waitForIdle()
        field().assertIsFocused()
        assertEquals(TextRange(3), field().fetchSemanticsNode().config[SemanticsProperties.TextSelectionRange])
        field().performTextInput("er")
        field().assertTextEquals("Older")
    }

    @Test
    fun `done and the button submit the text as it is at that moment`() = runComposeUiTest {
        show(EditTextListModel(id = 1L, hint = "Name", submitLabel = "Save"))
        field().requestFocus()
        // Without the waits, no coroutine or recomposition runs between the two.
        runWithoutImplicitWait {
            field().performTextInput("typed")
            field().performImeAction()
        }
        assertEquals(listOf<SageAction>(SageAction.EditTextSubmitted(1L, "typed")), sent)

        field().performTextInput("!")
        onNodeWithText("Save").performClick()
        assertEquals(SageAction.EditTextSubmitted(1L, "typed!"), sent.last())
    }

    @Test
    fun `a blank text can't be submitted unless the row allows it`() = runComposeUiTest {
        show(EditTextListModel(id = 1L, hint = "Name", initialText = "Old", submitLabel = "Save"))
        field().performTextReplacement("  ")
        waitForIdle()
        onNodeWithText("Save").assertIsNotEnabled()
        field().performImeAction()
        waitForIdle()
        assertTrue(sent.isEmpty(), "Sent actions: $sent")
    }

    @Test
    fun `an empty text is submitted when the row allows it`() = runComposeUiTest {
        show(EditTextListModel(id = 1L, hint = "Name", submitLabel = "Save", allowEmpty = true))
        onNodeWithText("Save").assertIsEnabled()
        field().performImeAction()
        waitForIdle()
        assertEquals(listOf<SageAction>(SageAction.EditTextSubmitted(1L, "")), sent)
    }

    @Test
    fun `the hint shows only while the field is empty`() = runComposeUiTest {
        show(EditTextListModel(id = 1L, hint = "Name"))
        onNodeWithText("Name").assertExists()
        field().performTextInput("x")
        waitForIdle()
        onNodeWithText("Name").assertDoesNotExist()
    }
}
