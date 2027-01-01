package net.sigmabeta.sage.ui.search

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
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.dp
import kotlinx.collections.immutable.toImmutableList
import net.sigmabeta.sage.appcomm.ActionSink
import net.sigmabeta.sage.components.ListModel
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals

/** Results that arrive some time after their query, with a section above the one that both queries found. */
@OptIn(ExperimentalTestApi::class)
class SearchScreenLateResultsTest {
    private class Row(override val dataId: Long) : ListModel() {
        override val columns = -1
    }

    private val games = List(60) { Row(it.toLong()) }
    private val songs = List(5) { Row(SONG + it) }

    private var query by mutableStateOf("a")
    private var rows by mutableStateOf<List<ListModel>>(games)

    private fun ComposeUiTest.show() {
        setContent {
            MaterialTheme {
                Box(Modifier.width(400.dp).height(400.dp)) {
                    SearchScreen(
                        listItems = rows.toImmutableList(),
                        query = query,
                        hint = "Search",
                        clearContentDescription = "Clear",
                        backContentDescription = "Back",
                        onQueryChange = {},
                        onClear = {},
                        onBack = {},
                        actionSink = ActionSink { },
                    ) { model, _, _, modifier, _ ->
                        Box(modifier.fillMaxWidth().height(40.dp).testTag("row-${model.dataId}"))
                    }
                }
            }
        }
        waitForIdle()
    }

    private fun ComposeUiTest.top(id: Long): Float =
        onNodeWithTag("row-$id").fetchSemanticsNode().positionInRoot.y

    private fun ComposeUiTest.scrollTo(index: Int) {
        onNodeWithTag(SEARCH_GRID_TAG).performScrollToIndex(index)
        waitForIdle()
    }

    private fun ComposeUiTest.findSongsToo() {
        rows = songs + games
        waitForIdle()
    }

    @Test
    fun `a section that arrives above the results shows at the top`() = runComposeUiTest {
        show()
        val firstTop = top(0)
        query = "ab"
        waitForIdle()
        findSongsToo()
        assertEquals(firstTop, top(SONG))
    }

    @Test
    fun `a section that arrives while the results still scroll back shows at the top`() = runComposeUiTest {
        show()
        val firstTop = top(0)
        scrollTo(40)
        mainClock.autoAdvance = false
        query = "ab"
        mainClock.advanceTimeBy(64)
        val firstRow = onAllNodesWithTag("row-0").fetchSemanticsNodes().firstOrNull()
        assertNotEquals(firstTop, firstRow?.positionInRoot?.y, "the rows arrive during the scroll")
        mainClock.autoAdvance = true
        findSongsToo()
        assertEquals(firstTop, top(SONG))
    }

    @Test
    fun `a section that arrives above results the user has scrolled leaves them in place`() = runComposeUiTest {
        show()
        query = "ab"
        waitForIdle()
        scrollTo(20)
        val place = top(20)
        findSongsToo()
        assertEquals(place, top(20))
    }

    private companion object {
        const val SONG = 100L
    }
}
