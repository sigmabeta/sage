package net.sigmabeta.sage.pdf

import coil3.key.Keyer
import coil3.request.Options

class PdfImageKeyer(
    private val hook: PdfCacheKeyHook = PdfCacheKeyHook.None,
) : Keyer<PdfConfigById> {
    override fun key(data: PdfConfigById, options: Options): String = with(data) {
        "pdf-$documentId-${hook.extraKey(data)}-alt=$isAltSelected-$pageNumber-$maxWidth-$maxHeight-v=$cacheVersion"
    }
}
