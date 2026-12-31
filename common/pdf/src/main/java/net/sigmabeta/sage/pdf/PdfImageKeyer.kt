package net.sigmabeta.sage.pdf

import coil3.key.Keyer
import coil3.request.Options

class PdfImageKeyer(
    private val hook: PdfCacheKeyHook = PdfCacheKeyHook.None,
) : Keyer<PdfConfigById> {
    override fun key(data: PdfConfigById, options: Options): String = with(data) {
        val key = "pdf-$documentId-${hook.extraKey(data)}-alt=$isAltSelected-$pageNumber-$maxWidth-$maxHeight" +
            "-v=$cacheVersion"
        // Only added when there is a range, so that images cached before ranges existed keep their keys.
        pageRange?.let { "$key-pages=${it.first}..${it.last}" } ?: key
    }
}
