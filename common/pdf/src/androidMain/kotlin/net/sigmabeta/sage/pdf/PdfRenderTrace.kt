package net.sigmabeta.sage.pdf

/**
 * Lets an app wrap each render in its own trace section. A section covers one whole-page render
 * ([PdfToBitmapRenderer], which an app usually reaches through [PdfImageDecoder.Factory]) or the page
 * renders of one `decodeRegion` call, every Page the region touches. It does not cover the bitmap
 * allocation, the dispatcher hop or the wait for the render lock. Pass different instances to the
 * page decoder and `PdfRendererDocumentRegionDecoderFactory` to tell the two apart. SAGE itself
 * traces nothing.
 */
interface PdfRenderTrace {
    /**
     * Runs [block], which does not suspend, and returns its result. [block] may throw: an
     * implementation must end its section in a `finally` and let the failure propagate, as
     * `androidx.tracing.trace { }` does.
     */
    fun <T> around(block: () -> T): T

    companion object {
        val None = object : PdfRenderTrace {
            override fun <T> around(block: () -> T): T = block()
        }
    }
}
