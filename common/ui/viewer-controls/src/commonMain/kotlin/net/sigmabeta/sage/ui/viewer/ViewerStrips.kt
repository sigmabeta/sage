package net.sigmabeta.sage.ui.viewer

import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import kotlinx.coroutines.launch
import net.sigmabeta.sage.appcomm.ActionSink
import net.sigmabeta.sage.pdf.DocumentRegionDecoder
import net.sigmabeta.sage.pdf.DocumentRegionDecoderSource
import net.sigmabeta.sage.pdf.PageMargins
import net.sigmabeta.sage.ui.pagestrip.DEFAULT_DOCUMENT_GAP
import net.sigmabeta.sage.ui.pagestrip.DecoderState
import net.sigmabeta.sage.ui.pagestrip.DocumentStrip
import net.sigmabeta.sage.ui.pagestrip.DocumentStripState
import net.sigmabeta.sage.ui.pagestrip.MarginTrim
import net.sigmabeta.sage.ui.pagestrip.PageStrip
import net.sigmabeta.sage.ui.pagestrip.PageStripState
import net.sigmabeta.sage.ui.pagestrip.StripDocument
import net.sigmabeta.sage.ui.pagestrip.TurnDirection

/**
 * One document in a [PageStrip] that fills the viewer, with the Turn buttons over it.
 *
 * Its taps, Turns, moves and zooms go to [actionSink] as [ViewerAction]s; [controls] says what to draw.
 *
 * @param decoder must supply its own paper, as `PagePaperDecoder` from `:common:ui:page-paper` does. The
 *   strip draws nothing behind its Pages, so ink on a transparent Page would be black on black.
 * @param modifier for the strip alone, not the buttons.
 * @param scrollFreelyInPortrait scrolls freely where the strip would otherwise go one Page per swipe.
 * @param trim shows the Pages larger, without their blank margins. Keep what [onMarginsFound] is given for the
 *   next time, as a [MarginTrim.Known].
 */
@Composable
fun BoxScope.ViewerPageStrip(
    state: PageStripState,
    decoder: DocumentRegionDecoder?,
    controls: ViewerControlsState,
    actionSink: ActionSink,
    modifier: Modifier = Modifier,
    scrollFreelyInPortrait: Boolean = false,
    pageDescription: (Int) -> String = { "page ${it + 1}" },
    turnButtons: TurnButtonOptions = TurnButtonOptions(),
    trim: MarginTrim = MarginTrim.Off,
    onMarginsFound: (PageMargins) -> Unit = {},
) {
    ReportZoom(state, { state.isZoomed }, actionSink)
    PageStrip(
        state = state,
        decoder = decoder,
        onTap = { actionSink.sendAction(ViewerAction.ScreenTapped) },
        modifier = modifier.fillMaxSize(),
        pageDescription = pageDescription,
        snapToPages = !scrollFreelyInPortrait,
        onMove = { actionSink.sendAction(ViewerAction.StripMoved) },
        trim = trim,
        onMarginsFound = onMarginsFound,
    )
    TurnButtons(
        canTurn = { if (it == TurnDirection.FORWARD) state.canTurnForward else state.canTurnBackward },
        isZoomed = state.isZoomed || controls.isZoomed,
        visible = controls.buttonsVisible,
        options = turnButtons,
        actionSink = actionSink,
        turn = state::turn,
    )
}

/**
 * Several documents in a [DocumentStrip] that fills the viewer, with the Turn buttons over it. Apart
 * from what a [DocumentStrip] takes, it is as [ViewerPageStrip].
 *
 * @param source its decoders must supply their own paper, as those of `PagePaperSource` from
 *   `:common:ui:page-paper` do. The strip draws nothing behind its Pages, so ink on a transparent Page
 *   would be black on black.
 * @param placeholder is as wide as all of its document's Pages. For one that failed to open, put a
 *   [ViewerError] in a [ViewerPlaceholder], which keeps it on the Page the reader is on.
 * @param onMarginsFound gets the margins of each document whose [StripDocument.trim] asks for them, with its key.
 */
@Composable
fun BoxScope.ViewerDocumentStrip(
    state: DocumentStripState,
    documents: List<StripDocument>,
    source: DocumentRegionDecoderSource,
    controls: ViewerControlsState,
    actionSink: ActionSink,
    modifier: Modifier = Modifier,
    scrollFreelyInPortrait: Boolean = false,
    pageDescription: (key: Any, page: Int) -> String = { _, page -> "page ${page + 1}" },
    turnButtons: TurnButtonOptions = TurnButtonOptions(),
    gap: Dp = DEFAULT_DOCUMENT_GAP,
    onMarginsFound: (key: Any, margins: PageMargins) -> Unit = { _, _ -> },
    placeholder: @Composable (key: Any, state: DecoderState) -> Unit = { _, _ -> },
) {
    ReportZoom(state, { state.isZoomed }, actionSink)
    DocumentStrip(
        state = state,
        documents = documents,
        source = source,
        onTap = { actionSink.sendAction(ViewerAction.ScreenTapped) },
        modifier = modifier.fillMaxSize(),
        pageDescription = pageDescription,
        gap = gap,
        snapToPages = !scrollFreelyInPortrait,
        onMove = { actionSink.sendAction(ViewerAction.StripMoved) },
        onMarginsFound = onMarginsFound,
        placeholder = placeholder,
    )
    TurnButtons(
        canTurn = { if (it == TurnDirection.FORWARD) state.canTurnForward else state.canTurnBackward },
        isZoomed = state.isZoomed || controls.isZoomed,
        visible = controls.buttonsVisible,
        options = turnButtons,
        actionSink = actionSink,
        turn = state::turn,
    )
}

/** Tells the viewer whenever [strip] zooms in or back out, as [isZoomed] reports it. */
@Composable
private fun ReportZoom(strip: Any, isZoomed: () -> Boolean, actionSink: ActionSink) {
    LaunchedEffect(strip) {
        snapshotFlow(isZoomed).collect { actionSink.sendAction(ViewerAction.ZoomChanged(it)) }
    }
}

/** Both Turn buttons, or neither while the strip [isZoomed]. */
@Composable
private fun BoxScope.TurnButtons(
    canTurn: (TurnDirection) -> Boolean,
    isZoomed: Boolean,
    visible: Boolean,
    options: TurnButtonOptions,
    actionSink: ActionSink,
    turn: suspend (TurnDirection) -> Unit,
) {
    // Outside the check: a Turn under way when a zoom hides the buttons isn't cancelled with them.
    val scope = rememberCoroutineScope()
    if (isZoomed) return
    TurnDirection.entries.reversed().forEach { direction ->
        TurnButton(
            direction = direction,
            canTurn = canTurn(direction),
            visible = visible,
            options = options,
            onClick = {
                actionSink.sendAction(ViewerAction.TurnButtonTapped(direction))
                scope.launch { turn(direction) }
            },
        )
    }
}
