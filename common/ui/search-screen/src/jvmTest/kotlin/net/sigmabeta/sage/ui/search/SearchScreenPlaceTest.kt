package net.sigmabeta.sage.ui.search

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.LocalSaveableStateRegistry
import androidx.compose.runtime.saveable.SaveableStateRegistry
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.dp
import kotlinx.collections.immutable.toImmutableList
import net.sigmabeta.sage.appcomm.ActionSink
import net.sigmabeta.sage.components.ListModel
import kotlin.test.Test
import kotlin.test.assertEquals

/** Where the results are scrolled to when the screen is left and shown again, as a navigator does it. */
@OptIn(ExperimentalTestApi::class)
class SearchScreenPlaceTest {
    private class Row(override val dataId: Long) : ListModel() {
        override val columns = -1
    }

    private var query by mutableStateOf("abc")
    private var isShown by mutableStateOf(true)
    private val firstRegistry = SaveableStateRegistry(null) { true }
    private var registry by mutableStateOf(firstRegistry)

    private fun ComposeUiTest.showScrolledDown() {
        val rows = List(60) { Row(it.toLong()) }.toImmutableList()
        setContent {
            CompositionLocalProvider(LocalSaveableStateRegistry provides registry) {
                if (registry === firstRegistry || isShown) {
                    val screens = rememberSaveableStateHolder()
                    if (isShown) {
                        screens.SaveableStateProvider("search") {
                            MaterialTheme {
                                Box(Modifier.width(400.dp).height(400.dp)) {
                                    SearchScreen(
                                        listItems = rows,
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
                    }
                }
            }
        }
        onNodeWithTag(SEARCH_GRID_TAG).performScrollToIndex(40)
        waitForIdle()
    }

    private fun ComposeUiTest.place(): Float = onNodeWithTag("row-40").fetchSemanticsNode().positionInRoot.y

    private fun ComposeUiTest.leave() {
        isShown = false
        waitForIdle()
        onNodeWithTag(SEARCH_GRID_TAG).assertDoesNotExist()
    }

    private fun ComposeUiTest.comeBack() {
        isShown = true
        waitForIdle()
    }

    @Test
    fun `coming back shows the results where they were`() = runComposeUiTest {
        showScrolledDown()
        val place = place()
        leave()
        comeBack()
        assertEquals(place, place())
    }

    @Test
    fun `a recreated host shows the results where they were`() = runComposeUiTest {
        // StateRestorationTester is not implemented on the JVM, so save and restore by hand.
        showScrolledDown()
        val place = place()
        val saved = firstRegistry.performSave()
        leave()
        registry = SaveableStateRegistry(saved) { true }
        comeBack()
        assertEquals(place, place())
    }

    @Test
    fun `a query that changed while the screen was away shows its results from the top`() = runComposeUiTest {
        showScrolledDown()
        leave()
        query = "abcd"
        comeBack()
        onNodeWithTag("row-0").assertIsDisplayed()
    }

    @Test
    fun `a query that changes after coming back shows its results from the top`() = runComposeUiTest {
        showScrolledDown()
        leave()
        comeBack()
        query = "abcd"
        waitForIdle()
        onNodeWithTag("row-0").assertIsDisplayed()
    }
}
