package net.sigmabeta.sage.ui.composables

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import androidx.lifecycle.viewmodel.compose.viewModel
import net.sigmabeta.sage.appcomm.ActionSink
import net.sigmabeta.sage.components.EditTextListModel
import net.sigmabeta.sage.components.ListModel
import net.sigmabeta.sage.components.SectionListModel

/**
 * Keeps what the user typed in the [EditTextListModel] rows among [items] for as long as the list has
 * them, even while they are not composed: scrolled out of a lazy list, in a pane that is laid out
 * another way, or on a screen or tab the user left. SAGE's list screens wrap their rows in it; a list
 * drawn without them does the same around its own.
 *
 * The text lives with the state that keeps the row open: in [actionSink] when that is a [ViewModel],
 * so every screen that shows this view model's rows shares the text, else in the current
 * `ViewModelStoreOwner`, where all lists with such a sink share it. With neither, it lasts as long as this composable.
 *
 * A row that leaves [items] or appears in them starts again from its model's initial text, so nothing
 * is left over from the last time it was open. Lists shown at the same time share a row's text, and
 * it stays while any of them has the row. A row inside a wrapper SAGE does not know (its own
 * sections, drag and swipe wrappers are followed) keeps its text only while it is composed.
 */
@Composable
fun KeepEditTextDrafts(
    items: List<ListModel>,
    actionSink: ActionSink,
    content: @Composable () -> Unit,
) {
    val drafts = editTextDraftsFor(actionSink)
    val openIds = remember(items) { buildSet { items.forEach { addEditTextIds(it) } } }
    val list = remember(drafts) { EditTextList(drafts, openIds) }
    // While composing, because a row that has just appeared may look for its draft in this same pass.
    // Doing it twice, or for a composition that is thrown away, changes nothing.
    list.update(openIds)
    DisposableEffect(list) {
        drafts.addList(list)
        onDispose { drafts.removeList(list) }
    }
    CompositionLocalProvider(LocalEditTextList provides list, content = content)
}

/** The draft of [model]'s row: the one its list kept, or a new one with the model's initial text. */
@Composable
internal fun rememberEditTextDraft(model: EditTextListModel): EditTextDraft {
    val list = LocalEditTextList.current
    val draft = remember(list, model.id) { list?.draftFor(model) ?: EditTextDraft(model.initialText) }
    DisposableEffect(draft) {
        draft.fieldCount++
        onDispose {
            draft.fieldCount--
            // The keyboard's unfinished word belongs to the field that is going away.
            if (draft.fieldCount == 0) draft.value = draft.value.copy(composition = null)
        }
    }
    return draft
}

/** The list around the current row, or null when nothing keeps its drafts. */
private val LocalEditTextList = staticCompositionLocalOf<EditTextList?> { null }

/** What is typed in one edit row. */
@Stable
internal class EditTextDraft(initialText: String) {
    // TextFieldValue (not a bare String) so the cursor can start at the end of the prefilled text.
    var value by mutableStateOf(TextFieldValue(initialText, TextRange(initialText.length)))

    /** How many composed fields show this text now. */
    var fieldCount = 0
}

/**
 * The drafts of one view model's rows, by row id, shared by every list that shows them. Main-thread confined, like
 * composition.
 */
internal class EditTextDrafts : AutoCloseable {
    private val drafts = mutableMapOf<Long, EditTextDraft>()

    /** The lists that are composed now. */
    private val lists = mutableSetOf<EditTextList>()

    fun addList(list: EditTextList) {
        lists += list
    }

    fun removeList(list: EditTextList) {
        lists -= list
    }

    fun draftFor(model: EditTextListModel): EditTextDraft =
        drafts.getOrPut(model.id) { EditTextDraft(model.initialText) }

    /** Forgets the text of a row that came or went in [list], unless another composed list has it open. */
    fun forget(id: Long, list: EditTextList) {
        if (lists.none { it !== list && it.hasOpen(id) }) drafts -= id
    }

    override fun close() = drafts.clear()
}

/** One composed list and the edit rows it has now. */
@Stable
internal class EditTextList(private val drafts: EditTextDrafts, private var openIds: Set<Long>) {
    /** Takes the list's current rows, and forgets the text of those that have come or gone. */
    fun update(ids: Set<Long>) {
        if (ids == openIds) return
        (openIds - ids).forEach { drafts.forget(it, this) }
        (ids - openIds).forEach { drafts.forget(it, this) }
        openIds = ids
    }

    fun hasOpen(id: Long): Boolean = id in openIds

    /** The draft every list of this view model shares for [model]'s row; null for a row this list lacks. */
    fun draftFor(model: EditTextListModel): EditTextDraft? =
        if (hasOpen(model.id)) drafts.draftFor(model) else null
}

@Composable
private fun editTextDraftsFor(actionSink: ActionSink): EditTextDrafts {
    val viewModel = actionSink as? ViewModel
        ?: LocalViewModelStoreOwner.current?.let { owner ->
            viewModel(viewModelStoreOwner = owner, key = DRAFTS_KEY) { EditTextDraftsViewModel() }
        }
    return remember(viewModel) { viewModel?.editTextDrafts() ?: EditTextDrafts() }
}

/** Holds the drafts of a screen whose sink is not a view model. */
private class EditTextDraftsViewModel : ViewModel()

private fun ViewModel.editTextDrafts(): EditTextDrafts =
    getCloseable(DRAFTS_KEY) ?: EditTextDrafts().also { addCloseable(DRAFTS_KEY, it) }

private fun MutableSet<Long>.addEditTextIds(model: ListModel) {
    when (model) {
        is EditTextListModel -> add(model.id)
        is SectionListModel -> model.sectionItems.forEach { addEditTextIds(it) }
        is DismissibleListModel -> addEditTextIds(model.content)
        is DraggableListModel -> addEditTextIds(model.content)
        else -> Unit
    }
}

private const val DRAFTS_KEY = "net.sigmabeta.sage.ui.composables.EditTextDrafts"
