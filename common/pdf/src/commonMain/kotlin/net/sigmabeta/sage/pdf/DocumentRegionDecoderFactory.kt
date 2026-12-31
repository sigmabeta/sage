package net.sigmabeta.sage.pdf

import okio.Path

/**
 * Opens a [DocumentRegionDecoder] for a PDF, or for the [PdfConfigById.pageRange] of one, which
 * [fileSource] finds. The platform subclasses
 * (`PdfRendererDocumentRegionDecoderFactory` on Android, `PdfBoxDocumentRegionDecoderFactory` on
 * desktop) supply the renderer; callers only use [open].
 *
 * @param scale virtual pixels per PDF point: the sharpest the document can be drawn. With the default
 *   of 4, a page stays sharp until it is drawn at more than 4 screen pixels per point.
 */
abstract class DocumentRegionDecoderFactory(
    private val fileSource: PdfFileSource,
    val scale: Float = DEFAULT_SCALE,
) : DocumentRegionDecoderSource {
    init {
        require(scale > 0f) { "Scale must be positive, was $scale." }
    }

    override suspend fun open(config: PdfConfigById): DocumentRegionDecoder {
        require(config.pageNumber == null) {
            "A document decoder shows every page; pageNumber must be null, was ${config.pageNumber}."
        }
        return openFile(fileSource.getPdf(config).path, scale, config.pageRange)
    }

    /** Opens [pageRange] of the PDF at [path], or all of it when null, and leaves no file open if that fails. */
    protected abstract suspend fun openFile(path: Path, scale: Float, pageRange: PdfPageRange?): DocumentRegionDecoder

    companion object {
        const val DEFAULT_SCALE = 4f
    }
}
