package net.sigmabeta.sage.ui.viewer

import androidx.compose.foundation.layout.BoxScope
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import net.sigmabeta.sage.appcomm.ActionSink
import net.sigmabeta.sage.pdf.DocumentRegionDecoderSource
import net.sigmabeta.sage.pdf.PageMargins
import net.sigmabeta.sage.ui.pagestrip.DEFAULT_DOCUMENT_GAP
import net.sigmabeta.sage.ui.pagestrip.DecoderState
import net.sigmabeta.sage.ui.pagestrip.DocumentStripState
import net.sigmabeta.sage.ui.pagestrip.StripDocument
import net.sigmabeta.sage.ui.pagestrip.rememberDocumentStripState

/**
 * An ordered list of documents read as one strip: a [ViewerDocumentStrip] that says which entry the reader
 * is in, and offers Retry and Skip on a document that could not be opened. Keep the reader's place in a
 * [DocumentListPlace].
 *
 * On a failed document the keys R and S retry and skip it, and the strip has both as accessibility
 * actions. The strip keeps the keyboard focus, so the Turn keys go on working. Only the buttons, those
 * keys and those actions retry or skip: a tap beside a button just brings the app's bars back.
 *
 * @param documents the entries to read, in order. Each key is the entry's own id, not its document's, as a
 *   document can be in the list twice. A key must be saveable, such as a Long or a String.
 * @param initialKey the entry to open at, on its 0-based [initialPage]. Only the first composition uses
 *   them, and a strip that is restored opens where it was.
 * @param onFocused gets the entry and the 0-based Page the reader is on: where the strip first is, then
 *   each change, also one that comes from [documents] changing.
 * @param onSkip the reader wants the entry left out. Take it from [documents], and the strip goes on to the
 *   next entry, or back to the previous one if there is no next.
 * @param modifier for the strip alone, not the buttons.
 * @param onMarginsFound gets the margins of each entry whose [StripDocument.trim] asks for them. They are the
 *   document's, so entries of the same Pages have the same.
 */
@Composable
fun BoxScope.ViewerDocumentList(
    documents: List<StripDocument>,
    initialKey: Any,
    initialPage: Int,
    source: DocumentRegionDecoderSource,
    controls: ViewerControlsState,
    actionSink: ActionSink,
    onFocused: (key: Any, page: Int) -> Unit,
    onSkip: (key: Any) -> Unit,
    failure: FailedDocumentOptions,
    modifier: Modifier = Modifier,
    scrollFreelyInPortrait: Boolean = false,
    pageDescription: (key: Any, page: Int) -> String = { _, page -> "page ${page + 1}" },
    turnButtons: TurnButtonOptions = TurnButtonOptions(),
    gap: Dp = DEFAULT_DOCUMENT_GAP,
    onMarginsFound: (key: Any, margins: PageMargins) -> Unit = { _, _ -> },
) {
    val strip = rememberDocumentStripState(initialKey, initialPage, onFocusedChange = onFocused)
    ReportFirstFocus(strip, onFocused)
    val failures = remember { mutableStateMapOf<Any, DecoderState.Failed>() }
    val focusedFailure = strip.focused?.key?.let { key ->
        failures[key]?.let { failed -> FocusedFailure(retry = failed.retry, skip = { onSkip(key) }) }
    }

    ViewerDocumentStrip(
        state = strip,
        documents = documents,
        source = source,
        controls = controls,
        actionSink = actionSink,
        modifier = modifier.failureActions(focusedFailure, failure),
        scrollFreelyInPortrait = scrollFreelyInPortrait,
        pageDescription = pageDescription,
        turnButtons = turnButtons,
        gap = gap,
        onMarginsFound = onMarginsFound,
        placeholder = { key, state ->
            if (state is DecoderState.Failed) {
                RecordFailure(failures, key, state)
                ViewerPlaceholder(key, strip, documents) {
                    FailedDocument(state, failure, onSkip = { onSkip(key) }, actionSink)
                }
            }
        },
    )
}

/**
 * Tells [onFocused] once where [strip] first focuses. The strip itself reports only changes, so one
 * restored on another entry than the app's would leave the app there until the next Turn.
 */
@Composable
private fun ReportFirstFocus(strip: DocumentStripState, onFocused: (key: Any, page: Int) -> Unit) {
    val currentOnFocused by rememberUpdatedState(onFocused)
    LaunchedEffect(strip) {
        val focused = snapshotFlow { strip.focused }.filterNotNull().first()
        currentOnFocused(focused.key, focused.page)
    }
}

/** Keeps in [failures], while the strip shows it, that the document of entry [key] failed to open. */
@Composable
private fun RecordFailure(failures: MutableMap<Any, DecoderState.Failed>, key: Any, failed: DecoderState.Failed) {
    DisposableEffect(failures, key, failed) {
        failures[key] = failed
        onDispose { if (failures[key] === failed) failures.remove(key) }
    }
}

/** The error in a failed document's place, whose buttons leave the keyboard focus with the strip. */
@Composable
private fun BoxScope.FailedDocument(
    failed: DecoderState.Failed,
    options: FailedDocumentOptions,
    onSkip: () -> Unit,
    actionSink: ActionSink,
) {
    ViewerError(
        failed = failed,
        message = options.message,
        retryLabel = options.retryLabel,
        actionSink = actionSink,
        showDebug = options.showDebug,
        retryOnPageTap = false,
        controlsTakeFocus = false,
    ) { focus ->
        Button(onClick = onSkip, modifier = focus) { Text(options.skipLabel) }
    }
}

/** What can be done about the failed document the reader is on. */
private class FocusedFailure(val retry: () -> Unit, val skip: () -> Unit)

/**
 * The keys and accessibility actions for [failure], if there is one. The keys are taken before the strip
 * sees them; every other key goes on to it.
 */
private fun Modifier.failureActions(failure: FocusedFailure?, options: FailedDocumentOptions): Modifier {
    if (failure == null) return this
    return this
        .onPreviewKeyEvent { event ->
            val action = failure.actionFor(event) ?: return@onPreviewKeyEvent false
            if (event.type == KeyEventType.KeyDown) action()
            true
        }
        .semantics {
            customActions = listOf(
                accessibilityAction(options.retryLabel, failure.retry),
                accessibilityAction(options.skipLabel, failure.skip),
            )
        }
}

/** What the key of [event] does, or null for another key or one held with Ctrl, Alt or Meta. */
private fun FocusedFailure.actionFor(event: KeyEvent): (() -> Unit)? = when {
    event.isCtrlPressed || event.isAltPressed || event.isMetaPressed -> null
    event.key == Key.R -> retry
    event.key == Key.S -> skip
    else -> null
}

private fun accessibilityAction(label: String, action: () -> Unit) = CustomAccessibilityAction(label) {
    action()
    true
}
