package net.sigmabeta.sage.pdf

import okio.Path

/** A PDF on local disk, and whether getting it meant a download (Coil reports this as the data source). */
data class PdfFile(
    val path: Path,
    val fromNetwork: Boolean,
)

/**
 * Where a PDF comes from. An app implements this to download, cache and choose between variants of a
 * document; [PdfImageFetcher] only needs the resulting local file.
 */
fun interface PdfFileSource {
    suspend fun getPdf(config: PdfConfigById): PdfFile
}
