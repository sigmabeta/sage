package net.sigmabeta.sage.ui.library

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import net.sigmabeta.sage.appcomm.ActionSink
import net.sigmabeta.sage.list.ListState
import net.sigmabeta.sage.list.ListViewModel
import net.sigmabeta.sage.list.WidthClass
import net.sigmabeta.sage.ui.MapStringProvider
import net.sigmabeta.sage.ui.SageComponentStrings
import net.sigmabeta.sage.ui.SageLibraryStrings
import net.sigmabeta.sage.ui.SageStringId
import net.sigmabeta.sage.ui.composables.Content
import net.sigmabeta.sage.ui.composables.ProvideSageRenderers
import net.sigmabeta.sage.ui.composables.SageRenderers
import net.sigmabeta.sage.ui.list.AdaptiveListScreen

/** Words of an app that keeps books. */
internal enum class BookStringId : SageStringId {
    RATIONALE,
    BOOKS_FOUND,
}

internal val bookStrings = MapStringProvider(
    SageComponentStrings.english + SageLibraryStrings.english + mapOf(
        BookStringId.RATIONALE to "Allow file access to find your books.",
        BookStringId.BOOKS_FOUND to "Books found",
    ),
)

@Composable
internal fun LibraryTheme(content: @Composable () -> Unit) {
    MaterialTheme {
        ProvideSageRenderers(
            stringProvider = bookStrings,
            renderers = SageRenderers(contentFor = ::libraryContentFor),
            content = content,
        )
    }
}

/** Hosts a library screen as an app's list entry does. */
@Composable
internal fun <S : ListState> LibraryScreen(viewModel: ListViewModel<S>) {
    val state by viewModel.state.collectAsState()
    LibraryScreen(state, viewModel::sendAction)
}

@Composable
internal fun LibraryScreen(state: ListState, actionSink: ActionSink) {
    LibraryTheme {
        AdaptiveListScreen(
            state = remember(state) { state.toActual(bookStrings) },
            actionSink = actionSink,
            showDebug = false,
            widthClass = WidthClass.COMPACT,
            sideMargin = 16.dp,
            modifier = Modifier,
        ) { model, sink, debug, rowModifier, padding -> model.Content(sink, debug, rowModifier, padding) }
    }
}
