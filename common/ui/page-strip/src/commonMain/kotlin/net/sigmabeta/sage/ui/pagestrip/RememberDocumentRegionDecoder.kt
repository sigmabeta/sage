package net.sigmabeta.sage.ui.pagestrip

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.awaitCancellation
import net.sigmabeta.sage.pdf.DocumentRegionDecoder
import net.sigmabeta.sage.pdf.DocumentRegionDecoderSource
import net.sigmabeta.sage.pdf.PdfConfigById

/**
 * Opens the whole document [config] addresses through [source], for a [PageStrip], and closes it
 * when [source] or [config] changes or the caller leaves the composition. A [DecoderState.Failed]
 * can be retried.
 *
 * @param config addresses the whole document, so its `pageNumber` must be null.
 */
@Composable
fun rememberDocumentRegionDecoder(
    source: DocumentRegionDecoderSource,
    config: PdfConfigById,
): DecoderState {
    var state by remember(source, config) { mutableStateOf<DecoderState>(DecoderState.Loading) }
    // Bumped by a failure's retry, to open the document again.
    var attempt by remember(source, config) { mutableIntStateOf(0) }
    LaunchedEffect(source, config, attempt) {
        // A download or a broken file must not take the composition down: report it instead.
        @Suppress("TooGenericExceptionCaught")
        val opened = try {
            source.open(config)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            state = DecoderState.Failed(failure) {
                state = DecoderState.Loading
                attempt++
            }
            return@LaunchedEffect
        }
        state = DecoderState.Ready(opened)
        try {
            awaitCancellation()
        } finally {
            opened.close()
        }
    }
    return state
}
