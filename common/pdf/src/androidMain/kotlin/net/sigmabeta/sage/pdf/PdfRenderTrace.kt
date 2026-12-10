package net.sigmabeta.sage.pdf

/**
 * Lets an app wrap each render in its own trace section. It covers whole-page renders
 * ([PdfToBitmapRenderer], [PdfImageDecoder]) and each `decodeRegion` call, which is one section for
 * every Page the region touches. Pass different instances to `PdfToBitmapRenderer` and
 * `PdfRendererDocumentRegionDecoderFactory` to tell the two apart. SAGE itself traces nothing.
 */
interface PdfRenderTrace {
    /** Runs [block], which does not suspend, and returns its result. */
    fun <T> around(block: () -> T): T

    companion object {
        val None = object : PdfRenderTrace {
            override fun <T> around(block: () -> T): T = block()
        }
    }
}
