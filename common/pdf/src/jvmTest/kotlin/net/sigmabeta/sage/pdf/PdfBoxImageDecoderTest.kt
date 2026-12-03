package net.sigmabeta.sage.pdf

import coil3.PlatformContext
import coil3.decode.DataSource
import coil3.decode.ImageSource
import coil3.fetch.SourceFetchResult
import coil3.request.Options
import kotlinx.coroutines.test.runTest
import net.sigmabeta.sage.logging.BasicHatchet
import okio.FileSystem
import okio.Path
import okio.Path.Companion.toOkioPath
import org.apache.pdfbox.pdmodel.PDDocument
import org.apache.pdfbox.pdmodel.PDPage
import org.apache.pdfbox.pdmodel.common.PDRectangle
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PdfBoxImageDecoderTest {
    private val options = Options(PlatformContext.INSTANCE)

    /** A two-page PDF: US Letter portrait (612 x 792 pt), then A5 landscape. */
    private fun fixturePdf(): Path {
        val file = File.createTempFile("fixture", ".pdf").apply { deleteOnExit() }
        PDDocument().use { document ->
            document.addPage(PDPage(PDRectangle.LETTER))
            document.addPage(PDPage(PDRectangle(PDRectangle.A5.height, PDRectangle.A5.width)))
            document.save(file)
        }
        return file.toOkioPath()
    }

    private fun result(path: Path, metadata: ImageSource.Metadata?, mimeType: String = PdfImageFetcher.MIMETYPE) =
        SourceFetchResult(
            source = ImageSource(path, FileSystem.SYSTEM, metadata = metadata),
            mimeType = mimeType,
            dataSource = DataSource.DISK,
        )

    private fun decoder(result: SourceFetchResult) = PdfBoxImageDecoder(BasicHatchet(), result, options)

    @Test
    fun rendersThePageToFitInsideTheRequestedSize() = runTest {
        val decoded = decoder(result(fixturePdf(), PdfMetadata(pageNumber = 0, maxWidth = 306, maxHeight = 306)))
            .decode()!!

        // Letter is 612 x 792 pt, so fitting 306 x 306 scales by 306/792, giving 237 x 306.
        assertEquals(306, decoded.image.height)
        assertTrue(decoded.image.width in 236..238, "width was ${decoded.image.width}")
    }

    @Test
    fun rendersTheRequestedPageNotTheFirst() = runTest {
        val decoded = decoder(result(fixturePdf(), PdfMetadata(pageNumber = 1, maxWidth = 420, maxHeight = 420)))
            .decode()!!

        // Page 1 is landscape (A5 rotated), so the width is the binding side.
        assertEquals(420, decoded.image.width)
        assertTrue(decoded.image.height < decoded.image.width)
    }

    @Test
    fun pageBeyondTheDocumentIsRejected() = runTest {
        val broken = decoder(result(fixturePdf(), PdfMetadata(pageNumber = 9, maxWidth = 100, maxHeight = 100)))

        assertFailsWith<IllegalArgumentException> { broken.decode() }
    }

    @Test
    fun otherMimeTypesAreLeftToOtherDecoders() = runTest {
        val other = result(fixturePdf(), PdfMetadata(0, 100, 100), mimeType = "image/png")

        assertNull(decoder(other).decode())
    }

    @Test
    fun sourcesWithoutPdfMetadataAreLeftToOtherDecoders() = runTest {
        assertNull(decoder(result(fixturePdf(), metadata = null)).decode())
    }
}
