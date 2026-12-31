package net.sigmabeta.sage.ui.paper

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import net.sigmabeta.sage.pdf.DocumentRegionDecoder
import net.sigmabeta.sage.pdf.DocumentRegionDecoderSource
import net.sigmabeta.sage.pdf.PdfConfigById

/**
 * Opens documents through [inner] and lays each on [paper], as [PagePaperDecoder] does: the source to
 * give a strip that opens its own documents. A document with no Pages has nothing to show, so it
 * fails to open, as a broken file would.
 */
class PagePaperSource(
    private val inner: DocumentRegionDecoderSource,
    private val paper: PagePaper,
    private val dispatcher: CoroutineDispatcher = Dispatchers.Default,
) : DocumentRegionDecoderSource {
    override suspend fun open(config: PdfConfigById): DocumentRegionDecoder {
        val opened = inner.open(config)
        if (opened.pageCount < 1) {
            opened.close()
            throw IllegalStateException("The document has no Pages.")
        }
        return PagePaperDecoder(opened, paper, dispatcher)
    }
}
