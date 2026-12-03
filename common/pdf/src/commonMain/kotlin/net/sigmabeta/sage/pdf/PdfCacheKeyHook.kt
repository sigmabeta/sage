package net.sigmabeta.sage.pdf

/**
 * Adds what makes an image cache entry unique beyond [PdfConfigById] itself, e.g. which part of a
 * song's sheet music is selected. The result is folded into [PdfImageKeyer]'s key.
 */
fun interface PdfCacheKeyHook {
    fun extraKey(config: PdfConfigById): String

    companion object {
        val None = PdfCacheKeyHook { "" }
    }
}
