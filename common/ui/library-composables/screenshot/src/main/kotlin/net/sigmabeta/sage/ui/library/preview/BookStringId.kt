package net.sigmabeta.sage.ui.library.preview

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import net.sigmabeta.sage.list.ListState
import net.sigmabeta.sage.list.WidthClass
import net.sigmabeta.sage.testing.screenshot.ListScreenPreview
import net.sigmabeta.sage.ui.MapStringProvider
import net.sigmabeta.sage.ui.SageComponentStrings
import net.sigmabeta.sage.ui.SageLibraryStrings
import net.sigmabeta.sage.ui.SageStringId
import net.sigmabeta.sage.ui.composables.ProvideSageRenderers
import net.sigmabeta.sage.ui.composables.SageRenderers
import net.sigmabeta.sage.ui.library.libraryContentFor

/** The words of an app that keeps books, which it adds to SAGE's own. */
internal enum class BookStringId : SageStringId {
    RATIONALE,
    BOOKS_FOUND,
    PAGES_FOUND,
    BOOKS_FAILED,
}

internal val bookStrings = MapStringProvider(
    SageComponentStrings.english + SageLibraryStrings.english + mapOf(
        BookStringId.RATIONALE to "To add your books, allow access to the files on this device.",
        BookStringId.BOOKS_FOUND to "Books found",
        BookStringId.PAGES_FOUND to "Pages found",
        BookStringId.BOOKS_FAILED to "Books failed",
    ),
)

@Composable
internal fun BookTheme(darkTheme: Boolean, content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = if (darkTheme) darkColorScheme() else lightColorScheme()) {
        ProvideSageRenderers(
            stringProvider = bookStrings,
            renderers = SageRenderers(contentFor = ::libraryContentFor),
            content = content,
        )
    }
}

@Composable
internal fun BookListPreview(state: ListState, darkTheme: Boolean, widthClass: WidthClass) = ListScreenPreview(
    screenState = state,
    stringProvider = bookStrings,
    syntheticWidthClass = widthClass,
    theme = { content -> BookTheme(darkTheme, content) },
)
