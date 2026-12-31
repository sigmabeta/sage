package net.sigmabeta.sage.pdf

import coil3.ImageLoader
import coil3.decode.DataSource
import coil3.decode.ImageSource
import coil3.fetch.Fetcher
import coil3.fetch.SourceFetchResult
import coil3.request.Options
import okio.FileSystem

/**
 * Fetches a page's PDF from a [PdfFileSource]. [fileSystem] is where the source's paths live: okio's
 * `FileSystem.SYSTEM` isn't visible from common code, so each platform's caller passes it.
 */
class PdfImageFetcher(
    private val fileSource: PdfFileSource,
    private val fileSystem: FileSystem,
    private val data: PdfConfigById,
) : Fetcher {
    override suspend fun fetch(): SourceFetchResult {
        val maxWidth = requireNotNull(data.maxWidth) { "PDFs must have a width specified." }
        val maxHeight = requireNotNull(data.maxHeight) { "PDFs must have a height specified." }
        val pageNumber = requireNotNull(data.pageNumber) { "PDFs must have a page number specified." }
        require(data.pageRange == null) { "An image shows one page of the file; pageRange must be null." }

        val pdfFile = fileSource.getPdf(data)

        return SourceFetchResult(
            source = ImageSource(
                file = pdfFile.path,
                fileSystem = fileSystem,
                metadata = PdfMetadata(pageNumber, maxWidth, maxHeight),
            ),
            dataSource = if (pdfFile.fromNetwork) DataSource.NETWORK else DataSource.DISK,
            mimeType = MIMETYPE,
        )
    }

    class Factory(
        private val fileSource: PdfFileSource,
        private val fileSystem: FileSystem,
    ) : Fetcher.Factory<PdfConfigById> {
        override fun create(
            data: PdfConfigById,
            options: Options,
            imageLoader: ImageLoader,
        ) = PdfImageFetcher(fileSource, fileSystem, data)
    }

    companion object {
        const val MIMETYPE = "application/pdf"
    }
}
