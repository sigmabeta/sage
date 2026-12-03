package net.sigmabeta.sage.ui.pagestrip

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import kotlinx.coroutines.awaitCancellation
import net.sigmabeta.sage.pdf.DocumentRegionDecoder
import net.sigmabeta.sage.pdf.DocumentRegionDecoderFactory
import net.sigmabeta.sage.pdf.PdfConfigById

/**
 * Opens the whole document [config] addresses through [factory], for a [PageStrip], and closes it
 * when [factory] or [config] changes or the caller leaves the composition.
 *
 * Returns null until the document is open, which [PageStrip] shows as loading. A failure to open
 * (a download or a broken file) is thrown in the composition's scope, so a caller that can recover
 * opens the decoder itself.
 *
 * @param config addresses the whole document, so its `pageNumber` must be null.
 */
@Composable
fun rememberDocumentRegionDecoder(
    factory: DocumentRegionDecoderFactory,
    config: PdfConfigById,
): DocumentRegionDecoder? {
    var decoder by remember(factory, config) { mutableStateOf<DocumentRegionDecoder?>(null) }
    LaunchedEffect(factory, config) {
        val opened = factory.open(config)
        decoder = opened
        try {
            awaitCancellation()
        } finally {
            opened.close()
        }
    }
    return decoder
}
