package net.sigmabeta.sage.ui.viewer

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import net.sigmabeta.sage.ui.pagestrip.DocumentStripState
import net.sigmabeta.sage.ui.pagestrip.StripDocument
import net.sigmabeta.sage.ui.pagestrip.StripFocus

/**
 * Draws [content], such as a [ViewerError], on one Page of a document that has no Pages to show. Use it
 * in the `placeholder` of a [ViewerDocumentStrip], which is as wide as all of the document's Pages:
 * something centred in that can be off screen.
 *
 * The Page is the one the reader is on. While they are on another document, it is this one's nearest
 * Page to that.
 *
 * @param key the document's, as the strip gives it to its placeholder.
 * @param strip the strip's state.
 * @param documents the strip's documents.
 */
@Composable
fun ViewerPlaceholder(
    key: Any,
    strip: DocumentStripState,
    documents: List<StripDocument>,
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit,
) {
    val shownPage = nearestPage(strip.focused, key, documents)
    // As the strip lays Pages: left to right, whatever the layout direction.
    Row(modifier.fillMaxSize(), horizontalArrangement = Arrangement.Absolute.Left) {
        repeat(documents.pageCountOf(key)) { page ->
            Box(Modifier.weight(1f).fillMaxHeight()) {
                if (page == shownPage) content()
            }
        }
    }
}

/** The Page of document [key] that is [focused], or else the one nearest to the [focused] document. */
private fun nearestPage(focused: StripFocus?, key: Any, documents: List<StripDocument>): Int {
    val lastPage = documents.pageCountOf(key) - 1
    val index = documents.indexOfFirst { it.key == key }
    val focusedIndex = documents.indexOfFirst { it.key == focused?.key }
    return when {
        focused == null -> 0
        focused.key == key -> focused.page.coerceIn(0, lastPage)
        index < focusedIndex -> lastPage
        else -> 0
    }
}

private fun List<StripDocument>.pageCountOf(key: Any): Int = firstOrNull { it.key == key }?.pageCount ?: 1
