package net.sigmabeta.sage.ui.composables

import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performTextInputSelection
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.test.withKeyDown
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import net.sigmabeta.sage.appcomm.ActionSink
import net.sigmabeta.sage.components.EditTextListModel
import net.sigmabeta.sage.components.TextFieldListModel
import net.sigmabeta.sage.ui.keyboardfocus.arrowKeyFocus
import kotlin.test.Test
import kotlin.test.assertEquals

/** The arrow keys in a text field that has something focusable on its left, on its right and below it. */
@OptIn(ExperimentalTestApi::class)
class TextFieldArrowKeysUiTest {
    /** The presses the field left to its parents. */
    private val leftOver = mutableListOf<Key>()

    private fun ComposeUiTest.show(
        direction: LayoutDirection = LayoutDirection.Ltr,
        row: @Composable () -> Unit,
    ) {
        setContent {
            MaterialTheme {
                CompositionLocalProvider(LocalLayoutDirection provides direction) {
                    Column(
                        Modifier
                            .arrowKeyFocus()
                            .onKeyEvent { event ->
                                if (event.type == KeyEventType.KeyDown) leftOver += event.key
                                false
                            },
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.size(40.dp).focusable())
                            Box(Modifier.width(300.dp)) { row() }
                            Box(Modifier.size(40.dp).focusable())
                        }
                        Box(Modifier.testTag("below").size(width = 380.dp, height = 40.dp).focusable())
                    }
                }
            }
        }
        field().requestFocus()
    }

    private fun ComposeUiTest.field() = onNode(hasSetTextAction())

    private fun ComposeUiTest.assertPress(key: Key, from: Int, to: Int) {
        field().performTextInputSelection(TextRange(from))
        field().performKeyInput { pressKey(key) }
        waitForIdle()
        field().assertIsFocused()
        assertEquals(TextRange(to), field().fetchSemanticsNode().config[SemanticsProperties.TextSelectionRange])
        assertEquals(emptyList(), leftOver, "$key from $from")
    }

    private fun ComposeUiTest.assertLeftAndRightStay() {
        assertPress(Key.DirectionLeft, from = 2, to = 1)
        assertPress(Key.DirectionRight, from = 2, to = 3)
        assertPress(Key.DirectionLeft, from = 0, to = 0)
        assertPress(Key.DirectionRight, from = 4, to = 4)
    }

    private fun ComposeUiTest.assertDownLeaves() {
        field().performTextInputSelection(TextRange(4))
        field().performKeyInput { pressKey(Key.DirectionDown) }
        waitForIdle()
        onNodeWithTag("below").assertIsFocused()
    }

    @Composable
    private fun FormRow(text: String = "text", masked: Boolean = false) = TextFieldListItem(
        model = TextFieldListModel(id = 1L, label = "Label", text = text, masked = masked),
        actionSink = ActionSink { },
        modifier = Modifier,
        padding = PaddingValues(0.dp),
    )

    @Composable
    private fun EditRow() = EditTextListItem(
        model = EditTextListModel(id = 1L, hint = "Hint", initialText = "text"),
        actionSink = ActionSink { },
        modifier = Modifier,
        padding = PaddingValues(0.dp),
    )

    @Test
    fun `Left and Right stay in a form field`() = runComposeUiTest {
        show { FormRow() }
        assertLeftAndRightStay()
    }

    @Test
    fun `Left and Right stay in a masked form field`() = runComposeUiTest {
        show { FormRow(masked = true) }
        assertLeftAndRightStay()
    }

    @Test
    fun `Left and Right stay in an edit field`() = runComposeUiTest {
        show { EditRow() }
        assertLeftAndRightStay()
    }

    @Test
    fun `Left and Right stay in a field with right-to-left text`() = runComposeUiTest {
        show(LayoutDirection.Rtl) { FormRow(text = "שלום") }
        assertPress(Key.DirectionLeft, from = 2, to = 3)
        assertPress(Key.DirectionRight, from = 2, to = 1)
        assertPress(Key.DirectionLeft, from = 4, to = 4)
        assertPress(Key.DirectionRight, from = 0, to = 0)
    }

    @Test
    fun `selecting and moving by word stay in the field at its edges`() = runComposeUiTest {
        show { FormRow() }
        val wordKey = if (System.getProperty("os.name").orEmpty().startsWith("Mac")) Key.AltLeft else Key.CtrlLeft
        listOf(0 to Key.DirectionLeft, 4 to Key.DirectionRight).forEach { (edge, key) ->
            listOf(Key.ShiftLeft, wordKey).forEach { modifier ->
                field().performTextInputSelection(TextRange(edge))
                field().performKeyInput { withKeyDown(modifier) { pressKey(key) } }
                waitForIdle()
                field().assertIsFocused()
                assertEquals(emptyList(), leftOver.filter { it == key }, "$modifier and $key")
            }
        }
    }

    @Test
    fun `Down leaves a form field`() = runComposeUiTest {
        show { FormRow() }
        assertDownLeaves()
    }
}
