package net.sigmabeta.sage.ui.viewer

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import net.sigmabeta.sage.ui.navscaffold.shellBarInsets
import net.sigmabeta.sage.ui.pagestrip.DocumentStripState
import net.sigmabeta.sage.ui.pagestrip.StripDocument
import net.sigmabeta.sage.ui.pagestrip.StripFocus

/**
 * Draws [content], such as a [ViewerError], on one Page of a document that has no Pages to show. Use it
 * in the `placeholder` of a [ViewerDocumentStrip], which is as wide as all of the document's Pages:
 * something centred in that can be off screen.
 *
 * The Page is the one the reader is on. While they are on another document, it is this one's nearest
 * Page to that. The Pages are counted as the strip lays them out, which is the document's real Page
 * count if it has ever opened. [content] stays clear of the shell's bars, which the strip is under.
 *
 * @param key the document's, as the strip gives it to its placeholder.
 * @param strip the strip's state.
 * @param documents the strip's documents, in its order.
 */
@Composable
fun ViewerPlaceholder(
    key: Any,
    strip: DocumentStripState,
    documents: List<StripDocument>,
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit,
) {
    // The strip's own count: a document that has opened before may have other Pages than its hint says.
    val pageCount = strip.pageCountOf(key) ?: documents.firstOrNull { it.key == key }?.pageCount ?: 1
    val shownPage = nearestPage(strip.focused, key, documents, lastPage = pageCount - 1)
    // The strip is under the shell's bars, and a Page can be at the very edge of it.
    val bars = shellBarInsets().asPaddingValues()
    // As the strip lays Pages: left to right, whatever the layout direction.
    Row(modifier.fillMaxSize(), horizontalArrangement = Arrangement.Absolute.Left) {
        repeat(pageCount) { page ->
            Box(Modifier.weight(1f).fillMaxHeight().padding(bars)) {
                if (page == shownPage) content()
            }
        }
    }
}

/** The Page of document [key] that is [focused], or else the one nearest to the [focused] document. */
private fun nearestPage(focused: StripFocus?, key: Any, documents: List<StripDocument>, lastPage: Int): Int {
    val index = documents.indexOfFirst { it.key == key }
    val focusedIndex = documents.indexOfFirst { it.key == focused?.key }
    return when {
        focused == null -> 0
        focused.key == key -> focused.page.coerceIn(0, lastPage)
        index < focusedIndex -> lastPage
        else -> 0
    }
}
