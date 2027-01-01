package net.sigmabeta.sage.ui.search

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.collections.immutable.toImmutableList
import net.sigmabeta.sage.appcomm.ActionSink
import net.sigmabeta.sage.components.ListModel
import net.sigmabeta.sage.ui.keyboardfocus.arrowKeyFocus
import kotlin.test.Test
import kotlin.test.assertTrue

/** Up and Down between the search box and the rows, with a navigation tab below the screen as an app has. */
@OptIn(ExperimentalTestApi::class)
class SearchScreenArrowKeysTest {
    private class Cell(override val dataId: Long, override val columns: Int) : ListModel()

    private fun ComposeUiTest.show(
        count: Int = 40,
        columns: Int = -1,
        rowHeight: Dp = 60.dp,
        areRowsFocusable: Boolean = true,
    ) {
        setContent {
            val inputModes = LocalInputModeManager.current
            LaunchedEffect(Unit) { inputModes.requestInputMode(InputMode.Keyboard) }
            MaterialTheme {
                Column(Modifier.width(400.dp).arrowKeyFocus()) {
                    Box(Modifier.height(500.dp)) {
                        SearchScreen(
                            listItems = List(count) { Cell(it.toLong(), columns) }.toImmutableList(),
                            query = "abc",
                            hint = "Search",
                            clearContentDescription = "Clear",
                            backContentDescription = "Back",
                            onQueryChange = {},
                            onClear = {},
                            onBack = {},
                            actionSink = ActionSink { },
                        ) { model, _, _, modifier, _ ->
                            val press = if (areRowsFocusable) Modifier.clickable { } else Modifier
                            Box(modifier.fillMaxWidth().height(rowHeight).testTag("row-${model.dataId}").then(press))
                        }
                    }
                    Box(Modifier.fillMaxWidth().height(40.dp).testTag("tab").clickable { })
                }
            }
        }
        waitForIdle()
        field().assertIsFocused()
    }

    private fun ComposeUiTest.field() = onNode(hasSetTextAction())

    private fun ComposeUiTest.press(key: Key) {
        onNode(isFocused()).performKeyInput { pressKey(key) }
        waitForIdle()
    }

    private fun ComposeUiTest.focusedRow(): Int {
        val node = onNode(isFocused()).fetchSemanticsNode()
        val row = node.config[SemanticsProperties.TestTag].removePrefix("row-").toInt()
        val fieldBottom = field().fetchSemanticsNode().boundsInRoot.bottom
        assertTrue(node.positionInRoot.y >= fieldBottom, "row $row is under the search box")
        return row
    }

    @Test
    fun `Down leads from the search box to the first row and Up leads back`() = runComposeUiTest {
        show()
        press(Key.DirectionDown)
        onNodeWithTag("row-0").assertIsFocused()
        press(Key.DirectionUp)
        field().assertIsFocused()
    }

    @Test
    fun `Up leads from every tile of the first line to the search box`() = runComposeUiTest {
        show(columns = 1)
        press(Key.DirectionDown)
        onNodeWithTag("row-0").assertIsFocused()
        press(Key.DirectionUp)
        field().assertIsFocused()

        press(Key.DirectionDown)
        press(Key.DirectionRight)
        onNodeWithTag("row-1").assertIsFocused()
        press(Key.DirectionUp)
        field().assertIsFocused()
    }

    @Test
    fun `Down leads to a row in view when the rows are scrolled`() = runComposeUiTest {
        show()
        onNodeWithTag(SEARCH_GRID_TAG).performScrollToIndex(20)
        waitForIdle()
        press(Key.DirectionDown)
        val row = focusedRow()
        assertTrue(row in 20..22, "row $row has the focus")
    }

    @Test
    fun `Down leads to a tile that is taller than the window and partly scrolled away`() = runComposeUiTest {
        show(count = 2, columns = 1, rowHeight = 900.dp)
        onNodeWithTag(SEARCH_GRID_TAG).performSemanticsAction(SemanticsActions.ScrollBy) { scrollBy ->
            assertTrue(scrollBy(0f, 200f))
        }
        waitForIdle()
        press(Key.DirectionDown)
        onNodeWithTag("row-0").assertIsFocused()
        press(Key.DirectionUp)
        field().assertIsFocused()
    }

    @Test
    fun `Up leads through the rows above the window to the search box`() = runComposeUiTest {
        show()
        onNodeWithTag(SEARCH_GRID_TAG).performScrollToIndex(6)
        waitForIdle()
        press(Key.DirectionDown)
        for (row in focusedRow() - 1 downTo 0) {
            press(Key.DirectionUp)
            onNodeWithTag("row-$row").assertIsFocused()
            focusedRow()
        }
        press(Key.DirectionUp)
        field().assertIsFocused()
    }

    @Test
    fun `Down leaves the screen when no row takes the focus`() = runComposeUiTest {
        show(areRowsFocusable = false)
        press(Key.DirectionDown)
        onNodeWithTag("tab").assertIsFocused()
    }

    @Test
    fun `Down leaves the screen when there are no rows`() = runComposeUiTest {
        show(count = 0)
        press(Key.DirectionDown)
        onNodeWithTag("tab").assertIsFocused()
    }
}
