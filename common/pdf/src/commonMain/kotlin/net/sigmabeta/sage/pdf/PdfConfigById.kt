package net.sigmabeta.sage.pdf

import net.sigmabeta.sage.images.PdfSize

data class PdfConfigById(
    val documentId: Long,
    val pageNumber: Int?,
    val isAltSelected: Boolean,
    val pdfSize: PdfSize,
    val maxWidth: Int? = null,
    val maxHeight: Int? = null,
    /**
     * Changes when the underlying document changes, so rendered-page caches miss instead of
     * serving an image produced from the previous document.
     */
    val cacheVersion: Long = 0L,
)
