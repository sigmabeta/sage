package net.sigmabeta.sage.ui.pagestrip

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.filterNotNull
import net.sigmabeta.sage.pdf.DocumentRegionDecoder
import net.sigmabeta.sage.pdf.DocumentRegionDecoderSource
import net.sigmabeta.sage.pdf.PageMargins
import net.sigmabeta.sage.pdf.PdfConfigById

/**
 * One document (a Sheet) in a [DocumentStrip].
 *
 * @property key identifies the document across changes to the list, and is saved with the Focused
 *   page, so it must be saveable: a Long, an Int or a String. Keys must be unique in the list.
 * @property config addresses the whole document, or the `pageRange` of a file to show as one, so its
 *   `pageNumber` must be null. Ranges of one file are separate documents, each with its own [key].
 * @property pageCount the Page count to lay out until the document opens; at least 1.
 * @property pageAspectHint a Page's `width / height` to lay out until the document opens, such as
 *   letter size or the last opened document's aspect. It is of the whole Page, whatever [trim] says.
 * @property trim whether to show the Pages without their blank margins. Each document of a strip has its own.
 */
data class StripDocument(
    val key: Any,
    val config: PdfConfigById,
    val pageCount: Int,
    val pageAspectHint: Float,
    val trim: MarginTrim = MarginTrim.Off,
) {
    init {
        require(pageCount >= 1) { "pageCount must be at least 1, was $pageCount" }
        require(pageAspectHint > 0f) { "pageAspectHint must be positive, was $pageAspectHint" }
    }
}

/** The default gap between two documents at the fitted size; it zooms with the Pages. */
val DEFAULT_DOCUMENT_GAP: Dp = 16.dp

/**
 * Several documents (Sheets) side by side in one horizontal strip of Pages, with [gap] between
 * them, panned and zoomed as one surface. It behaves as a [PageStrip] does across the whole list:
 *
 * - Paging (with [snapToPages], unzoomed, in a viewport narrow for the Focused page's document)
 *   crosses from a document's last Page to the next one's first in one drag, at most one Page per
 *   drag; a drag that ends in the gap springs back. Keys and [DocumentStripState.turn] cross
 *   documents the same way, and stop at the strip's ends.
 * - Zoomed in a narrow viewport, pans stay inside the Focused page's document; wide, or unzoomed,
 *   they cross the whole strip (see [panBounds]).
 * - The Focused page is kept by its document's key: when [documents] changes, or a document opens
 *   with a shape other than its hint, the Focused page stays where it is on screen. If its document
 *   is removed, the next document in the list is focused on its first Page, or else the previous on
 *   its last.
 *
 * The strip opens its own documents through [source], and only a window of them: the Focused page's
 * document and its neighbours, and any document on screen. A document leaving the window has its
 * decodes cancelled, then is closed, and its tiles are dropped, so memory follows the window rather
 * than the list's length. Until a document opens its place is sized from its
 * [StripDocument.pageCount] and [StripDocument.pageAspectHint]; once open, its real shape wins.
 * While it is opening or has failed to, [placeholder] is drawn in its place with its
 * [DecoderState] (whose [DecoderState.Failed.retry] opens it again), panned and zoomed with the
 * strip.
 *
 * [onMove] is called as [PageStrip]'s is. The Focused page changing because [documents] did, or
 * because one opened with a shape other than its hint, isn't the reader's doing and doesn't call it.
 *
 * A document whose [StripDocument.trim] is [MarginTrim.Find] has its margins looked for while it is open, and
 * [onMarginsFound] gets them with its key. Keep them, and pass them as [MarginTrim.Known] the next time.
 *
 * @throws IllegalArgumentException if two of [documents] share a key.
 *
 * Each Page of an open document is a semantics node described by [pageDescription] with the
 * document's key and the 0-based Page, and the strip is announced as one horizontal scroller.
 */
@Composable
fun DocumentStrip(
    state: DocumentStripState,
    documents: List<StripDocument>,
    source: DocumentRegionDecoderSource,
    onTap: () -> Unit,
    modifier: Modifier = Modifier,
    pageDescription: (key: Any, page: Int) -> String = { _, page -> "page ${page + 1}" },
    gap: Dp = DEFAULT_DOCUMENT_GAP,
    snapToPages: Boolean = true,
    onMove: () -> Unit = {},
    onMarginsFound: (key: Any, margins: PageMargins) -> Unit = { _, _ -> },
    placeholder: @Composable (key: Any, state: DecoderState) -> Unit = { _, _ -> },
) {
    remember(documents) { requireUniqueKeys(documents) }
    val currentDocuments by rememberUpdatedState(documents)
    val currentOnMarginsFound by rememberUpdatedState(onMarginsFound)
    val opened = remember(state) {
        OpenDocuments(state, { currentDocuments }, { key, margins -> currentOnMarginsFound(key, margins) })
    }
    val window by remember(state) { derivedStateOf { documentWindow(state, currentDocuments) } }
    val recent = remember(state) { RecentlyLeft() }
    // Decided here rather than in an effect, so a document leaving the window is never closed for a
    // frame and then reopened.
    val kept = window + recent.update(window, documents)
    documents.forEach { document ->
        if (document.key in kept) key(document.key) { OpenDocument(opened, document, source) }
    }
    SideEffect { opened.forgetFailuresExcept(documents) }

    // A document's real shape replaces its hint only between gestures that telephoto owns: its
    // offset jumps when its content changes, which would show mid-pinch or mid-fling. Its margins wait for more.
    val wanted = documents.map { opened.placeOf(it) }
    val currentWanted by rememberUpdatedState(wanted)
    var applied by remember(state) { mutableStateOf(wanted) }
    LaunchedEffect(state) {
        snapshotFlow { currentWanted.takeIf { !state.telephotoBusy() }?.let { state.trimmable(it, applied) } }
            .filterNotNull()
            .collect { applied = it }
    }
    val gapPx = with(LocalDensity.current) { gap.toPx() }
    val scope = rememberCoroutineScope()

    StripFrame(state, onTap, onMove, modifier, snapToPages) {
        val places = applied
        SideEffect { if (places.isEmpty()) state.onEmptied(scope) }
        if (places.isNotEmpty()) {
            StripContent(
                state = state,
                slots = places.mapNotNull { opened.slotFor(it) },
                shapeFor = { viewport: Size ->
                    StripShape(
                        documents = places.map { it.shape },
                        keys = places.map { it.key },
                        opened = places.map { it.opened },
                        gap = gapPx,
                        viewport = viewport,
                        margins = places.map { it.margins },
                    )
                },
                pageDescription = pageDescription,
                placeholder = placeholder,
            )
        }
    }
}

private fun requireUniqueKeys(documents: List<StripDocument>) {
    val seen = HashSet<Any>(documents.size)
    documents.forEach { document ->
        require(seen.add(document.key)) { "Document keys must be unique; ${document.key} is repeated" }
    }
}

/**
 * A document's place in the strip: the shape of its [whole] Pages, real once [opened], else from its hints, and the
 * [margins] they are trimmed by.
 */
internal data class DocumentPlace(
    val key: Any,
    val config: PdfConfigById,
    val whole: StripDocumentShape,
    val opened: Boolean,
    val margins: PageMargins,
) {
    val shape: StripDocumentShape get() = whole.trimmedBy(margins)
}

/** The [wanted] places, each with the margins it has in [applied] for as long as it can't be trimmed otherwise. */
private fun DocumentStripState.trimmable(wanted: List<DocumentPlace>, applied: List<DocumentPlace>) =
    if (wanted.all { it.margins == PageMargins.None } && applied.all { it.margins == PageMargins.None }) {
        wanted
    } else {
        val now = applied.associateBy { it.key }
        wanted.map { place ->
            val before = now[place.key]?.takeIf { it.config == place.config } ?: return@map place
            if (before.margins == place.margins || mayTrimBy(place.margins)) {
                place
            } else {
                place.copy(margins = before.margins)
            }
        }
    }

/**
 * The documents a [DocumentStrip] keeps open: the Focused page's document and its neighbours in
 * [documents], and every document the viewport shows.
 */
private fun documentWindow(state: DocumentStripState, documents: List<StripDocument>): Set<Any> {
    val keys = documents.map { it.key }
    val focused = keys.indexOf(state.rawFocus.key).coerceAtLeast(0)
    val window = (focused - 1..focused + 1).mapNotNullTo(mutableSetOf()) { keys.getOrNull(it) }
    val shape = state.shape
    val scroll = state.drawnScroll
    if (shape != null && scroll != null) {
        val (layout, offset) = scroll
        shape.keys.forEachIndexed { document, key ->
            val onScreen = layout.documentEnd(document) > offset &&
                layout.documentStart(document) < offset + layout.viewportWidth
            if (onScreen && key in keys) window += key
        }
    }
    return window
}

/** Opens [document] through [source] while it is in the window, and again on each retry. */
@Composable
private fun OpenDocument(opened: OpenDocuments, document: StripDocument, source: DocumentRegionDecoderSource) {
    LaunchedEffect(source, document.config, opened.attempt(document.key)) {
        opened.open(document.key, document.config, source)
    }
}

/**
 * The documents that left a [DocumentStrip]'s window most recently, kept open a little longer so
 * that scrolling back and forth across the window's edge doesn't reopen and decode them again.
 */
private class RecentlyLeft {
    private var lastWindow = emptySet<Any>()
    private var recent = emptyList<Any>()

    /** The documents to keep open besides [window], after the window has moved to [window]. */
    fun update(window: Set<Any>, documents: List<StripDocument>): List<Any> {
        if (window != lastWindow) {
            val keys = documents.mapTo(mutableSetOf()) { it.key }
            recent = ((lastWindow - window).toList() + recent)
                .filter { it !in window && it in keys }
                .distinct()
                .take(WINDOW_SLACK)
            lastWindow = window
        }
        return recent
    }
}

/** How many documents that left the window stay open. */
private const val WINDOW_SLACK = 2

/**
 * The documents a [DocumentStrip] has open, by key, and the real shape of each document it has
 * opened, which it keeps after closing the document.
 */
private class OpenDocuments(
    private val state: DocumentStripState,
    private val documents: () -> List<StripDocument>,
    private val onMarginsFound: (key: Any, margins: PageMargins) -> Unit,
) {
    private class Entry(val config: PdfConfigById, val decoderState: DecoderState, val tiles: DocumentTiles?)

    private val entries = mutableStateMapOf<Any, Entry>()

    private val learned = mutableStateMapOf<Any, Pair<PdfConfigById, StripDocumentShape>>()

    /** The margins found in each document, kept after closing it. */
    private val found = mutableStateMapOf<Any, Pair<PdfConfigById, PageMargins>>()

    /** Documents that failed to open, kept until their retry runs, so the window never retries them. */
    private val failures = mutableStateMapOf<Any, Entry>()

    /** Each document's open attempt, bumped by a retry. */
    private val attempts = mutableStateMapOf<Any, Int>()

    fun attempt(key: Any): Int = attempts[key] ?: 0

    fun forgetFailuresExcept(documents: List<StripDocument>) {
        val keys = documents.mapTo(mutableSetOf()) { it.key }
        failures.keys.retainAll(keys)
    }

    fun placeOf(document: StripDocument): DocumentPlace {
        val real = learned[document.key]?.takeIf { it.first == document.config }?.second
        return DocumentPlace(
            key = document.key,
            config = document.config,
            whole = real ?: StripDocumentShape(document.pageCount, document.pageAspectHint),
            opened = real != null,
            margins = document.trim.margins(foundIn(document.key, document.config)),
        )
    }

    private fun foundIn(key: Any, config: PdfConfigById): PageMargins? =
        found[key]?.takeIf { it.first == config }?.second

    /** True while the app wants the margins of document [key] and they weren't found before. */
    private fun wantsMargins(key: Any, config: PdfConfigById): Boolean =
        documents().any { it.key == key && it.trim == MarginTrim.Find } && foundIn(key, config) == null

    private suspend fun findMargins(key: Any, config: PdfConfigById, decoder: DocumentRegionDecoder) {
        val margins = state.findMarginsOf(decoder, isWanted = { wantsMargins(key, config) })
        found[key] = config to margins
        onMarginsFound(key, margins)
    }

    /**
     * What [place] shows: its Pages once open and laid out at their real shape, the placeholder
     * while it is opening or has failed, and nothing while it is out of the window.
     */
    fun slotFor(place: DocumentPlace): StripSlot? {
        val entry = entries[place.key]?.takeIf { it.config == place.config } ?: return null
        val tiles = entry.tiles
        return when {
            tiles != null && place.opened -> StripSlot.Drawn(tiles)
            entry.decoderState is DecoderState.Ready -> StripSlot.Waiting(place.key, DecoderState.Loading)
            else -> StripSlot.Waiting(place.key, entry.decoderState)
        }
    }

    /**
     * Opens [config] as document [key] and decodes its tiles until cancelled; then cancels its
     * decodes, waits for them to end, and only then closes it. A failure to open is kept as
     * [DecoderState.Failed] with [retry] until cancelled.
     */
    suspend fun open(key: Any, config: PdfConfigById, source: DocumentRegionDecoderSource) {
        val failure = failures[key]?.takeIf { it.config == config }
        if (failure != null) {
            showWhileInWindow(key, failure)
            return
        }
        // A newer open of the same key may start before this one has wound down.
        val loading = Entry(config, DecoderState.Loading, tiles = null)
        entries[key] = loading
        var current = loading
        try {
            // A download or a broken file must not take the strip down: report it instead, an Error too.
            @Suppress("TooGenericExceptionCaught")
            val decoder = try {
                source.open(config)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Throwable) {
                val retry = {
                    failures.remove(key)
                    attempts[key] = attempt(key) + 1
                }
                current = Entry(config, DecoderState.Failed(failure, retry), tiles = null)
                failures[key] = current
                entries[key] = current
                awaitCancellation()
            }
            try {
                // A source can hand back its decoder after the document left the window: close it at
                // once, recording nothing from it.
                currentCoroutineContext().ensureActive()
                val tiles = DocumentTiles(state, key, decoder)
                learned[key] = config to StripDocumentShape(decoder.pageCount, decoder.pageAspectRatio)
                current = Entry(config, DecoderState.Ready(decoder), tiles)
                entries[key] = current
                tiles.decodeUntilCancelled(
                    isSearchWanted = { wantsMargins(key, config) },
                    search = { findMargins(key, config, decoder) },
                )
            } finally {
                // Its decodes have all ended here; stop drawing its tiles, then close it.
                if (entries[key] === current) entries.remove(key)
                decoder.close()
            }
        } finally {
            if (entries[key] === current) entries.remove(key)
        }
    }

    /** Shows a kept [failure] for [key] until cancelled. */
    private suspend fun showWhileInWindow(key: Any, failure: Entry) {
        entries[key] = failure
        try {
            awaitCancellation()
        } finally {
            if (entries[key] === failure) entries.remove(key)
        }
    }
}
