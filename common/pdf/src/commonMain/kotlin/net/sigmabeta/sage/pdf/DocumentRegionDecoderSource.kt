package net.sigmabeta.sage.pdf

/**
 * Opens a [DocumentRegionDecoder] for a document. [DocumentRegionDecoderFactory] is the real one,
 * over a PDF file; a test or a preview can open a fake from the config alone.
 */
fun interface DocumentRegionDecoderSource {
    /**
     * [config] addresses a document, not one Page of it, so its `pageNumber` must be null. With a
     * `pageRange`, the decoder's document is those Pages alone. Throws if it can't be opened.
     */
    suspend fun open(config: PdfConfigById): DocumentRegionDecoder
}
