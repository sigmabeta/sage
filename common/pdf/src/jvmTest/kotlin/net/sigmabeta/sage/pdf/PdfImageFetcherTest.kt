package net.sigmabeta.sage.pdf

import coil3.PlatformContext
import coil3.decode.DataSource
import coil3.request.Options
import kotlinx.coroutines.test.runTest
import net.sigmabeta.sage.images.PdfSize
import okio.FileSystem
import okio.Path.Companion.toPath
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs

class PdfImageFetcherTest {
    private val config = PdfConfigById(
        documentId = 5L,
        pageNumber = 2,
        isAltSelected = false,
        pdfSize = PdfSize.FILL,
        maxWidth = 320,
        maxHeight = 480,
    )

    private fun fetcher(source: PdfFileSource, data: PdfConfigById = config) =
        PdfImageFetcher(source, FileSystem.SYSTEM, data)

    @Test
    fun returnsTheSourcesFileWithPageAndSizeMetadata() = runTest {
        val path = "/tmp/sheet.pdf".toPath()
        val result = fetcher({ PdfFile(path, fromNetwork = false) }).fetch()

        assertEquals(path, result.source.file())
        assertEquals(PdfImageFetcher.MIMETYPE, result.mimeType)
        assertEquals(PdfMetadata(pageNumber = 2, maxWidth = 320, maxHeight = 480), result.source.metadata)
    }

    @Test
    fun diskFileIsReportedAsDisk() = runTest {
        val result = fetcher({ PdfFile("/a.pdf".toPath(), fromNetwork = false) }).fetch()

        assertEquals(DataSource.DISK, result.dataSource)
    }

    @Test
    fun downloadedFileIsReportedAsNetwork() = runTest {
        val result = fetcher({ PdfFile("/a.pdf".toPath(), fromNetwork = true) }).fetch()

        assertEquals(DataSource.NETWORK, result.dataSource)
    }

    @Test
    fun passesTheRequestedConfigToTheSource() = runTest {
        var seen: PdfConfigById? = null
        fetcher({
            seen = it
            PdfFile("/a.pdf".toPath(), fromNetwork = false)
        }).fetch()

        assertEquals(config, seen)
    }

    @Test
    fun configWithoutAPageIsRejected() = runTest {
        assertFailsWith<IllegalArgumentException> {
            fetcher({ error("unused") }, config.copy(pageNumber = null)).fetch()
        }
    }

    /** Its page number would be ambiguous: counted from the file's first Page, or from the range's. */
    @Test
    fun configWithARangeIsRejected() = runTest {
        assertFailsWith<IllegalArgumentException> {
            fetcher({ PdfFile("/a.pdf".toPath(), fromNetwork = false) }, config.copy(pageRange = PdfPageRange(2, 3)))
                .fetch()
        }
    }

    @Test
    fun factoryBuildsAFetcherOverItsSource() = runTest {
        val factory = PdfImageFetcher.Factory({ PdfFile("/f.pdf".toPath(), fromNetwork = true) }, FileSystem.SYSTEM)
        val fetcher = factory.create(config, Options(PlatformContext.INSTANCE), imageLoader())

        assertIs<PdfImageFetcher>(fetcher)
        assertEquals("/f.pdf".toPath(), fetcher.fetch().source.file())
    }

    private fun imageLoader() = coil3.ImageLoader.Builder(PlatformContext.INSTANCE).build()
}
