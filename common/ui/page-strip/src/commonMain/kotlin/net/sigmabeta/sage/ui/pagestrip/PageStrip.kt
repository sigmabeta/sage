package net.sigmabeta.sage.ui.pagestrip

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Size
import net.sigmabeta.sage.pdf.DocumentRegionDecoder
import net.sigmabeta.sage.pdf.PageMargins

/**
 * Every Page of a document side by side in one horizontal strip, panned and zoomed as one surface.
 *
 * - With [snapToPages] on, in a narrow viewport (a Page fills its width, as in portrait, so
 *   [PageStripLayout.isWide] is false) and unzoomed, the strip pages: it follows one finger and
 *   settles on the next Page, the previous one or back (see [pageAfterDrag]), animating as a Turn
 *   does, and focuses it. Otherwise swipes and drags scroll freely. Pinch, or the wheel with ctrl,
 *   cmd or alt, zooms the whole strip.
 * - Left/Right and PageUp/PageDown Turn (see [PageStripState.turn]). The strip asks for keyboard
 *   focus when it is first shown.
 * - A tap calls [onTap], and a double tap zooms. The strip draws no controls of its own. Controls
 *   drawn over it must consume the release of every tap they handle: the strip counts an unconsumed
 *   release towards its own tap and double tap, so two quick taps on a button would also zoom.
 * - [onMove] is called when the reader moves the strip: once a drag or a pinch ends, and whenever
 *   the Focused page changes other than by the strip being laid out again, as after a Turn, a fling
 *   or an accessibility service's scroll. One swipe can call it twice. A tap doesn't, and nor does a
 *   mouse wheel that stays on the Page.
 * - Each Page is a semantics node with [pageDescription] as its content description, and its bounds
 *   follow the pan and zoom, so a test can tell which Pages are fully visible.
 * - When the strip's size changes, its Pages are resized with it in that same frame, so the strip can
 *   follow bars that slide in and out. The Focused page stays, and back at its old size the strip is
 *   where it was. Turns, flings and gestures go on. Nothing is decoded until the size is still.
 * - Its scroll semantics pan like a drag, or while paging Turn one Page in the sign of the scroll.
 *
 * The pixels come from [decoder], decoded tile by tile at the resolution the zoom needs over a
 * low-resolution layer of the whole strip. A null [decoder] means the document is still loading,
 * and nothing is drawn. The caller owns the decoder and closes it.
 *
 * With a [trim] the Pages are shown without the blank margins they all share, and so larger. Keep what
 * [onMarginsFound] is given, and pass it as [MarginTrim.Known] the next time the document is opened.
 */
@Composable
fun PageStrip(
    state: PageStripState,
    decoder: DocumentRegionDecoder?,
    onTap: () -> Unit,
    modifier: Modifier = Modifier,
    pageDescription: (Int) -> String = { "page ${it + 1}" },
    snapToPages: Boolean = true,
    onMove: () -> Unit = {},
    trim: MarginTrim = MarginTrim.Off,
    onMarginsFound: (PageMargins) -> Unit = {},
) {
    StripFrame(state.strip, onTap, onMove, modifier, snapToPages) {
        if (decoder != null) {
            val margins = rememberMargins(state.strip, decoder, trim, onMarginsFound)
            SingleDocumentContent(state.strip, decoder, margins, pageDescription)
        }
    }
}

/** [decoder]'s Pages as the strip's one document, with no gap; the caller owns the decoder. */
@Composable
private fun SingleDocumentContent(
    state: DocumentStripState,
    decoder: DocumentRegionDecoder,
    margins: PageMargins,
    pageDescription: (Int) -> String,
) {
    val tiles = remember(decoder) { DocumentTiles(state, SingleDocument, decoder) }
    // Decodes run in this effect, so a new decoder cancels the old one's decodes.
    LaunchedEffect(tiles) { tiles.decodeUntilCancelled() }
    val document = StripDocumentShape(decoder.pageCount, decoder.pageAspectRatio).trimmedBy(margins)
    StripContent(
        state = state,
        slots = listOf(StripSlot.Drawn(tiles)),
        shapeFor = { viewport: Size ->
            StripShape(
                documents = listOf(document),
                keys = listOf(SingleDocument),
                opened = listOf(true),
                gap = 0f,
                viewport = viewport,
                margins = listOf(margins),
            )
        },
        pageDescription = { _, page -> pageDescription(page) },
    )
}
