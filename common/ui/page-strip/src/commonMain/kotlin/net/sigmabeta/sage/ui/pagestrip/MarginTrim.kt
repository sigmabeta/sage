package net.sigmabeta.sage.ui.pagestrip

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import net.sigmabeta.sage.pdf.DocumentRegionDecoder
import net.sigmabeta.sage.pdf.PageMargins
import net.sigmabeta.sage.pdf.findMargins

/** Whether a strip shows a document's Pages without their blank margins, so that the music is larger. */
sealed interface MarginTrim {
    /** The whole Pages. */
    data object Off : MarginTrim

    /**
     * The strip looks for the margins in the background. It shows the whole Pages until it has them, and tells its
     * `onMarginsFound` what it found.
     */
    data object Find : MarginTrim

    /** [margins] found before: the document is trimmed from the first frame, and nothing is looked for. */
    data class Known(val margins: PageMargins) : MarginTrim
}

/** The margins to trim by, when the strip has [found] some or null for none yet. */
internal fun MarginTrim.margins(found: PageMargins?): PageMargins = when (this) {
    MarginTrim.Off -> PageMargins.None
    MarginTrim.Find -> found ?: PageMargins.None
    is MarginTrim.Known -> margins
}

/** This document's shape with its Pages trimmed by [margins]. */
internal fun StripDocumentShape.trimmedBy(margins: PageMargins): StripDocumentShape =
    if (margins == PageMargins.None) this else copy(pageAspect = margins.trimmedAspect(pageAspect))

/**
 * True when a document may be trimmed by [margins] now: while nothing moves the strip and it isn't zoomed, as the
 * Pages change size. Going back to whole Pages doesn't wait for the zoom: only the reader asks for that.
 */
internal fun DocumentStripState.mayTrimBy(margins: PageMargins): Boolean =
    isAtRest && (margins == PageMargins.None || !isZoomed)

/**
 * The tiles being decoded for a strip, which the search for margins lets go first. Renders of a document run one
 * after another, so a tile waits for one Page of the search at most.
 */
internal class TileWork {
    private var running by mutableIntStateOf(0)
    private val looking = Mutex()

    fun track(decode: Job) {
        running++
        decode.invokeOnCompletion { running-- }
    }

    /** Runs [look] once no tile is being decoded and not [isBusy], one at a time for all documents of the strip. */
    suspend fun whenQuiet(isBusy: () -> Boolean, look: suspend () -> Unit) = looking.withLock {
        snapshotFlow { running == 0 && !isBusy() }.first { it }
        look()
    }
}

/** The margins of [decoder]'s Pages, looked for without getting in the way of this strip, and only while [isWanted]. */
internal suspend fun DocumentStripState.findMarginsOf(
    decoder: DocumentRegionDecoder,
    isWanted: () -> Boolean = { true },
): PageMargins = decoder.findMargins { look ->
    // Not in line for its turn while it isn't wanted, which would hold up the strip's other documents.
    snapshotFlow(isWanted).first { it }
    tileWork.whenQuiet(isBusy = { !isAtRest }, look)
}

/**
 * The margins a strip of one document trims [decoder]'s Pages by now, looked for if [trim] says so. What was
 * found is kept for as long as the document is the same one, also when a wrapper recolours it anew.
 */
@Composable
internal fun rememberMargins(
    state: DocumentStripState,
    decoder: DocumentRegionDecoder,
    trim: MarginTrim,
    onMarginsFound: (PageMargins) -> Unit,
): PageMargins {
    val document = decoder.original
    val currentOnFound by rememberUpdatedState(onMarginsFound)
    var found by remember(document) { mutableStateOf<PageMargins?>(null) }
    val isWanted = trim == MarginTrim.Find && found == null
    LaunchedEffect(state, document, isWanted) {
        if (isWanted) {
            val margins = state.findMarginsOf(document)
            found = margins
            currentOnFound(margins)
        }
    }

    val wanted by rememberUpdatedState(trim.margins(found))
    var shown by remember(document) { mutableStateOf(wanted) }
    LaunchedEffect(state, document) {
        snapshotFlow { wanted.takeIf { it != shown && state.mayTrimBy(it) } }.filterNotNull().collect { shown = it }
    }
    return shown
}
