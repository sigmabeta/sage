package net.sigmabeta.sage.ui.list

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusManager
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performTextInputSelection
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toImmutableList
import net.sigmabeta.sage.appcomm.ActionSink
import net.sigmabeta.sage.appcomm.SageAction
import net.sigmabeta.sage.components.EditTextListModel
import net.sigmabeta.sage.components.ListModel
import net.sigmabeta.sage.components.SectionListModel
import net.sigmabeta.sage.list.ColumnType
import net.sigmabeta.sage.list.ListStateActual
import net.sigmabeta.sage.list.WidthClass
import net.sigmabeta.sage.ui.composables.EditTextListItem
import kotlin.test.Test
import kotlin.test.assertEquals

/** What the user typed in an edit row, while the app's state keeps the row's card open or closes it. */
@OptIn(ExperimentalTestApi::class)
class EditTextDraftUiTest {
    private class FillerRow(override val dataId: Long) : ListModel() {
        override val columns = 1
    }

    /** Holds which card is open, as an app's view model does. Closes it on Cancel and Submit. */
    private class CardViewModel :
        ViewModel(),
        ActionSink {
        var openId by mutableStateOf<Long?>(CARD)
        val submitted = mutableListOf<String>()

        override fun sendAction(action: SageAction) {
            when (action) {
                is SageAction.EditTextCancelled -> openId = null

                is SageAction.EditTextSubmitted -> {
                    submitted += action.text
                    openId = null
                }

                else -> Unit
            }
        }
    }

    private lateinit var focusManager: FocusManager

    private fun editRow(id: Long) =
        EditTextListModel(id = id, hint = "Hint", initialText = "Initial $id", submitLabel = "Save")

    private fun stateOf(
        openId: Long?,
        columnType: ColumnType = ColumnType.One,
        wrap: (ListModel) -> ListModel = { it },
    ) = ListStateActual(
        columnType = columnType,
        listItems = buildList {
            if (openId != null) add(wrap(editRow(openId)))
            addAll((100L..140L).map(::FillerRow))
        }.toImmutableList(),
    )

    @Composable
    private fun Cards(
        state: ListStateActual,
        sink: ActionSink,
        widthClass: WidthClass = WidthClass.COMPACT,
    ) {
        AdaptiveListScreen(
            state = state,
            actionSink = sink,
            showDebug = false,
            widthClass = widthClass,
            sideMargin = 0.dp,
            modifier = Modifier,
        ) { model, rowSink, _, modifier, padding ->
            when (model) {
                is EditTextListModel -> EditTextListItem(model, rowSink, modifier, padding)
                else -> Box(modifier.fillMaxWidth().height(60.dp))
            }
        }
    }

    private fun ComposeUiTest.show(content: @Composable () -> Unit) {
        setContent {
            focusManager = LocalFocusManager.current
            MaterialTheme { Box(Modifier.width(1000.dp).height(600.dp)) { content() } }
        }
    }

    private fun ComposeUiTest.field() = onNode(hasSetTextAction())

    /** Types [TYPED] with the cursor in the middle of it. */
    private fun ComposeUiTest.type() {
        field().performTextReplacement(TYPED)
        field().performTextInputSelection(TextRange(CURSOR))
        waitForIdle()
    }

    private fun ComposeUiTest.assertDraftKept() {
        field().assertTextEquals(TYPED)
        assertEquals(
            TextRange(CURSOR),
            field().fetchSemanticsNode().config[SemanticsProperties.TextSelectionRange],
        )
    }

    @Test
    fun `typed text in either pane survives changing between one and two panes`() = runComposeUiTest {
        val viewModel = CardViewModel()
        var widthClass by mutableStateOf(WidthClass.EXPANDED)
        show {
            val cards = @Composable { Cards(stateOf(viewModel.openId), viewModel) }
            ListDetailLayout(widthClass = widthClass, list = cards, detail = {})
        }
        type()

        widthClass = WidthClass.COMPACT
        waitForIdle()
        assertDraftKept()
        widthClass = WidthClass.EXPANDED
        waitForIdle()
        assertDraftKept()

        onNodeWithText("Save").performClick()
        assertEquals(listOf(TYPED), viewModel.submitted)
    }

    @Test
    fun `typed text survives moving from the detail pane to a screen of its own`() = runComposeUiTest {
        val viewModel = CardViewModel()
        var widthClass by mutableStateOf(WidthClass.EXPANDED)
        show {
            val cards = @Composable { Cards(stateOf(viewModel.openId), viewModel) }
            if (widthClass == WidthClass.EXPANDED) {
                ListDetailLayout(widthClass = widthClass, list = {}, detail = cards)
            } else {
                cards()
            }
        }
        type()

        widthClass = WidthClass.COMPACT
        waitForIdle()
        assertDraftKept()
    }

    @Test
    fun `typed text survives leaving the screen and coming back`() = runComposeUiTest {
        val viewModel = CardViewModel()
        var shown by mutableStateOf(true)
        show { if (shown) Cards(stateOf(viewModel.openId), viewModel) }
        type()

        shown = false
        waitForIdle()
        shown = true
        waitForIdle()
        assertDraftKept()
    }

    @Test
    fun `typed text survives scrolling the row out of the list`() = runComposeUiTest {
        val viewModel = CardViewModel()
        show { Cards(stateOf(viewModel.openId), viewModel) }
        type()

        // A focused row stays composed, so it has to lose the focus first.
        runOnIdle { focusManager.clearFocus() }
        onNode(hasScrollAction() and !hasSetTextAction()).performScrollToIndex(40)
        waitForIdle()
        field().assertDoesNotExist()
        onNode(hasScrollAction() and !hasSetTextAction()).performScrollToIndex(0)
        waitForIdle()
        assertDraftKept()
    }

    @Test
    fun `typed text survives changing between a list and a grid`() = runComposeUiTest {
        val viewModel = CardViewModel()
        var widthClass by mutableStateOf(WidthClass.COMPACT)
        show { Cards(stateOf(viewModel.openId, ColumnType.Regular(300)), viewModel, widthClass) }
        type()

        widthClass = WidthClass.EXPANDED
        waitForIdle()
        assertDraftKept()
        widthClass = WidthClass.COMPACT
        waitForIdle()
        assertDraftKept()
    }

    @Test
    fun `a row inside a section keeps its text too, until the section drops it`() = runComposeUiTest {
        val viewModel = CardViewModel()
        var shown by mutableStateOf(true)
        show {
            if (shown) {
                val sections = stateOf(viewModel.openId) { row ->
                    SectionListModel(dataId = 50, dontUnroll = true, sectionItems = persistentListOf(row))
                }
                ListScreen(sections, viewModel, false, 0.dp, Modifier) { model, sink, _, modifier, padding ->
                    val row = (model as? SectionListModel)?.sectionItems?.single()
                    if (row is EditTextListModel) EditTextListItem(row, sink, modifier, padding)
                }
            }
        }
        type()
        shown = false
        waitForIdle()
        shown = true
        waitForIdle()
        assertDraftKept()

        reopen(viewModel)
        field().assertTextEquals("Initial $CARD")
    }

    @Test
    fun `typed text survives in a reorderable list`() = runComposeUiTest {
        val viewModel = CardViewModel()
        var shown by mutableStateOf(true)
        show {
            if (shown) {
                ReorderableScreen(
                    state = stateOf(viewModel.openId),
                    actionSink = viewModel,
                    showDebug = false,
                    sideMargin = 0.dp,
                    modifier = Modifier,
                ) { model, sink, _, _, _, modifier, padding ->
                    if (model is EditTextListModel) EditTextListItem(model, sink, modifier, padding)
                }
            }
        }
        type()
        shown = false
        waitForIdle()
        shown = true
        waitForIdle()
        assertDraftKept()
    }

    @Test
    fun `a sink that is no view model keeps the text with the screen's view models`() = runComposeUiTest {
        val viewModel = CardViewModel()
        val owner = object : ViewModelStoreOwner {
            override val viewModelStore = ViewModelStore()
        }
        var shown by mutableStateOf(true)
        show {
            CompositionLocalProvider(LocalViewModelStoreOwner provides owner) {
                if (shown) Cards(stateOf(viewModel.openId), ActionSink { viewModel.sendAction(it) })
            }
        }
        type()
        shown = false
        waitForIdle()
        shown = true
        waitForIdle()
        assertDraftKept()
    }

    @Test
    fun `a card reopened after Cancel or Submit starts from the initial text`() = runComposeUiTest {
        val viewModel = CardViewModel()
        show { Cards(stateOf(viewModel.openId), viewModel) }

        listOf("Cancel", "Save").forEach { button ->
            type()
            onNodeWithText(button).performClick()
            waitForIdle()
            field().assertDoesNotExist()
            viewModel.openId = CARD
            waitForIdle()
            field().assertTextEquals("Initial $CARD")
        }
    }

    @Test
    fun `a card closed while its screen is away and then reopened starts from the initial text`() = runComposeUiTest {
        val viewModel = CardViewModel()
        var shown by mutableStateOf(true)
        show { if (shown) Cards(stateOf(viewModel.openId), viewModel) }
        type()

        shown = false
        waitForIdle()
        viewModel.openId = null
        shown = true
        waitForIdle()
        viewModel.openId = CARD
        waitForIdle()
        field().assertTextEquals("Initial $CARD")
    }

    @Test
    fun `a card for another id starts from its own initial text`() = runComposeUiTest {
        val viewModel = CardViewModel()
        show { Cards(stateOf(viewModel.openId), viewModel) }
        type()

        viewModel.openId = OTHER_CARD
        waitForIdle()
        field().assertTextEquals("Initial $OTHER_CARD")
        viewModel.openId = CARD
        waitForIdle()
        field().assertTextEquals("Initial $CARD")
    }

    private fun ComposeUiTest.reopen(viewModel: CardViewModel) {
        viewModel.openId = null
        waitForIdle()
        viewModel.openId = CARD
        waitForIdle()
    }

    private companion object {
        const val CARD = 1L
        const val OTHER_CARD = 2L
        const val TYPED = "Typed text"
        const val CURSOR = 3
    }
}
