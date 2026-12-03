package net.sigmabeta.sage.pdf

/**
 * Opens a [DocumentRegionDecoder] for a whole document. [DocumentRegionDecoderFactory] is the real one,
 * over a PDF file; a test or a preview can open a fake from the config alone.
 */
fun interface DocumentRegionDecoderSource {
    /** [config] addresses the whole document, so its `pageNumber` must be null. */
    suspend fun open(config: PdfConfigById): DocumentRegionDecoder
}
