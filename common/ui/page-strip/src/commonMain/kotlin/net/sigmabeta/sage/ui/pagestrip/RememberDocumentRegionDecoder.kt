package net.sigmabeta.sage.ui.pagestrip

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.awaitCancellation
import net.sigmabeta.sage.pdf.DocumentRegionDecoder
import net.sigmabeta.sage.pdf.DocumentRegionDecoderFactory
import net.sigmabeta.sage.pdf.PdfConfigById

/**
 * Opens the whole document [config] addresses through [factory], for a [PageStrip], and closes it
 * when [factory] or [config] changes or the caller leaves the composition.
 *
 * @param config addresses the whole document, so its `pageNumber` must be null.
 */
@Composable
fun rememberDocumentRegionDecoder(
    factory: DocumentRegionDecoderFactory,
    config: PdfConfigById,
): DecoderState {
    var state by remember(factory, config) { mutableStateOf<DecoderState>(DecoderState.Loading) }
    LaunchedEffect(factory, config) {
        // A download or a broken file must not take the composition down: report it instead.
        @Suppress("TooGenericExceptionCaught")
        val opened = try {
            factory.open(config)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            state = DecoderState.Failed(failure)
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
