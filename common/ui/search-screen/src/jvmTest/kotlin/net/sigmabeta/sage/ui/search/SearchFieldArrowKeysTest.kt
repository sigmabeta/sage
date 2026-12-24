package net.sigmabeta.sage.ui.search

import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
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
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import net.sigmabeta.sage.ui.keyboardfocus.arrowKeyFocus
import kotlin.test.Test
import kotlin.test.assertEquals

/** The arrow keys in the search box, which has its back and clear buttons on either side and here results below. */
@OptIn(ExperimentalTestApi::class)
class SearchFieldArrowKeysTest {
    /** The presses the field left to its parents. */
    private val leftOver = mutableListOf<Key>()

    private fun ComposeUiTest.show(text: String, direction: LayoutDirection = LayoutDirection.Ltr) {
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
                        SearchField(
                            text = text,
                            hint = "Search",
                            clearContentDescription = "Clear",
                            backContentDescription = "Back",
                            onValueChange = {},
                            onClear = {},
                            onBack = {},
                        )
                        Box(Modifier.testTag("result").fillMaxWidth().height(40.dp).focusable())
                    }
                }
            }
        }
        waitForIdle()
        field().assertIsFocused()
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

    @Test
    fun `Left and Right stay in the search box`() = runComposeUiTest {
        show("text")
        assertPress(Key.DirectionLeft, from = 2, to = 1)
        assertPress(Key.DirectionRight, from = 2, to = 3)
        assertPress(Key.DirectionLeft, from = 0, to = 0)
        assertPress(Key.DirectionRight, from = 4, to = 4)
    }

    @Test
    fun `Left and Right stay in the search box with right-to-left text`() = runComposeUiTest {
        show("שלום", LayoutDirection.Rtl)
        assertPress(Key.DirectionLeft, from = 2, to = 3)
        assertPress(Key.DirectionRight, from = 2, to = 1)
        assertPress(Key.DirectionLeft, from = 4, to = 4)
        assertPress(Key.DirectionRight, from = 0, to = 0)
    }

    @Test
    fun `Down leaves the search box for the results`() = runComposeUiTest {
        show("text")
        field().performTextInputSelection(TextRange(4))
        field().performKeyInput { pressKey(Key.DirectionDown) }
        waitForIdle()
        onNodeWithTag("result").assertIsFocused()
    }
}
