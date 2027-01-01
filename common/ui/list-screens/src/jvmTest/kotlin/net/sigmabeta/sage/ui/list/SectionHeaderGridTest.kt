package net.sigmabeta.sage.ui.list

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.dp
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toImmutableList
import net.sigmabeta.sage.appcomm.ActionSink
import net.sigmabeta.sage.appcomm.SageAction
import net.sigmabeta.sage.components.ListModel
import net.sigmabeta.sage.components.SectionHeaderListModel
import net.sigmabeta.sage.list.ColumnType
import net.sigmabeta.sage.list.ListStateActual
import kotlin.test.Test

@OptIn(ExperimentalTestApi::class)
class SectionHeaderGridTest {
    private class Row(override val dataId: Long) : ListModel() {
        override val columns = 1
    }

    private object NoSink : ActionSink {
        override fun sendAction(action: SageAction) = Unit
    }

    private val items = persistentListOf(
        SectionHeaderListModel(title = "Setlists", dataId = 1L),
        Row(2L),
        SectionHeaderListModel(title = "Setlists", dataId = 3L),
    ).toImmutableList()

    @Test
    fun `a grid shows two headings with the same title and different ids`() = runComposeUiTest {
        setContent {
            Box(Modifier.width(400.dp).height(768.dp)) {
                GridScreen(
                    state = ListStateActual(columnType = ColumnType.Regular(200), listItems = items),
                    actionSink = NoSink,
                    showDebug = false,
                    numberOfColumns = 2,
                    staggered = false,
                    allowHorizScroller = false,
                    sideMargin = 0.dp,
                    modifier = Modifier,
                ) { model, _, _, modifier, _ ->
                    Box(modifier.fillMaxWidth().height(40.dp).testTag("row-${model.dataId}"))
                }
            }
        }
        onNodeWithTag("row-1").assertIsDisplayed()
        onNodeWithTag("row-3").assertIsDisplayed()
    }
}
