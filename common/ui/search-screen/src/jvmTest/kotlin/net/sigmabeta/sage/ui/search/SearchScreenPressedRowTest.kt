package net.sigmabeta.sage.ui.search

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.click
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.dp
import kotlinx.collections.immutable.toImmutableList
import net.sigmabeta.sage.appcomm.ActionSink
import net.sigmabeta.sage.components.ListModel
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** A mouse press on a result that the window cuts off gives it the focus and leaves the grid where it is. */
@OptIn(ExperimentalTestApi::class)
class SearchScreenPressedRowTest {
    private class Row(override val dataId: Long) : ListModel() {
        override val columns = -1
    }

    @Test
    fun `a pressed result stays where it is`() = runComposeUiTest {
        setContent {
            MaterialTheme {
                Box(Modifier.width(300.dp).height(WINDOW.dp)) {
                    SearchScreen(
                        listItems = List(20) { Row(it.toLong()) }.toImmutableList(),
                        query = "",
                        hint = "Search",
                        clearContentDescription = "Clear",
                        backContentDescription = "Back",
                        onQueryChange = {},
                        onClear = {},
                        onBack = {},
                        actionSink = ActionSink { },
                    ) { model, _, _, modifier, _ ->
                        Box(modifier.fillMaxWidth().height(ROW.dp).testTag("row-${model.dataId}").clickable { })
                    }
                }
            }
        }
        waitForIdle()
        fun top(id: Int) = onNodeWithTag("row-$id").fetchSemanticsNode().positionInRoot.y / density.density
        val cutOff = (0 until 20).first { top(it) + ROW > WINDOW }
        val before = top(cutOff)
        assertTrue(before + PRESS < WINDOW, "the press lands in the part of the row that shows")

        onNodeWithTag("row-$cutOff").performMouseInput { click(Offset(20f, PRESS * density)) }
        waitForIdle()

        assertEquals(before, top(cutOff))
    }

    private companion object {
        const val ROW = 200f
        const val WINDOW = 500f
        const val PRESS = 4f
    }
}
