package net.sigmabeta.sage.ui.composables

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.v2.runComposeUiTest
import net.sigmabeta.sage.appcomm.ActionSink
import net.sigmabeta.sage.appcomm.SageAction
import net.sigmabeta.sage.components.SearchHistoryListModel
import kotlin.test.Test
import kotlin.test.assertEquals

@OptIn(ExperimentalTestApi::class)
class SearchHistoryListItemTest {
    private data object Open : SageAction()

    private data object Remove : SageAction()

    @Test
    fun `the remove button is spoken as the model names it`() = runComposeUiTest {
        val sent = mutableListOf<SageAction>()
        val model = SearchHistoryListModel(1L, "jazz", Open, Remove, removeDescription = "Remove jazz")
        setContent {
            MaterialTheme { SearchHistoryListItem(model, ActionSink { sent += it }, Modifier, PaddingValues()) }
        }
        onNode(hasContentDescription("Remove jazz") and hasClickAction()).performClick()
        assertEquals(listOf<SageAction>(Remove), sent)
    }
}
