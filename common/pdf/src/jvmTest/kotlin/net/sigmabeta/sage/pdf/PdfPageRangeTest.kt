package net.sigmabeta.sage.pdf

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import kotlinx.coroutines.test.runTest
import net.sigmabeta.sage.images.PdfSize
import okio.Path.Companion.toOkioPath
import org.apache.pdfbox.pdmodel.PDDocument
import org.apache.pdfbox.pdmodel.PDPage
import org.apache.pdfbox.pdmodel.PDPageContentStream
import org.apache.pdfbox.pdmodel.common.PDRectangle
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import java.awt.Color as AwtColor

/** A run of a file's Pages opened as if it were the whole document. */
class PdfPageRangeTest {
    /** A cover and a back page of 200 x 300 pt, around three 400 x 300 pt Pages, each in its own colour. */
    private val book: File = File.createTempFile("book", ".pdf").apply {
        deleteOnExit()
        PDDocument().use { document ->
            PAGES.forEach { (colour, width) ->
                val page = PDPage(PDRectangle(width, HEIGHT))
                document.addPage(page)
                PDPageContentStream(document, page).use { content ->
                    content.setNonStrokingColor(colour)
                    content.addRect(0f, 0f, width, HEIGHT)
                    content.fill()
                }
            }
            document.save(this)
        }
    }

    private fun config(range: PdfPageRange?) = PdfConfigById(
        documentId = 1L,
        pageNumber = null,
        isAltSelected = false,
        pdfSize = PdfSize.FILL,
        pageRange = range,
    )

    private suspend fun open(range: PdfPageRange?): DocumentRegionDecoder =
        PdfBoxDocumentRegionDecoderFactory(
            fileSource = { PdfFile(book.toOkioPath(), fromNetwork = false) },
            scale = 1f,
        ).open(config(range))

    private fun ImageBitmap.colourAt(x: Int, y: Int): AwtColor {
        val pixels = IntArray(width * height).also { readPixels(it) }
        val colour = Color(pixels[y * width + x])
        return AwtColor(colour.red, colour.green, colour.blue, colour.alpha)
    }

    /** The colour in the middle of each Page of the strip, for Pages [pageWidth] px wide. */
    private suspend fun DocumentRegionDecoder.pageColours(pageWidth: Int): List<AwtColor> {
        val strip = decodeRegion(IntRect(0, 0, imageSize.width, imageSize.height), sampleSize = 1)
        return (0 until pageCount).map { strip.colourAt(it * pageWidth + pageWidth / 2, imageSize.height / 2) }
    }

    @Test
    fun `a range is laid out as a document of its own Pages, shaped by its first`() = runTest {
        open(PdfPageRange(first = 1, last = 2)).use { decoder ->
            assertEquals(2, decoder.pageCount)
            assertEquals(IntSize(800, 300), decoder.imageSize)
            assertEquals(4f / 3f, decoder.pageAspectRatio, 0.001f)
        }
    }

    @Test
    fun `a range shows its own Pages and nothing either side of them`() = runTest {
        open(PdfPageRange(first = 1, last = 2)).use { decoder ->
            assertEquals(listOf(AwtColor.GREEN, AwtColor.BLUE), decoder.pageColours(pageWidth = 400))

            val before = decoder.decodeRegion(IntRect(-100, 0, 0, 100), sampleSize = 1)
            val after = decoder.decodeRegion(IntRect(800, 0, 900, 100), sampleSize = 1)
            assertEquals(0, before.colourAt(50, 50).alpha, "the cover isn't shown")
            assertEquals(0, after.colourAt(50, 50).alpha, "the Page after the range isn't shown")
        }
    }

    private companion object {
        const val HEIGHT = 300f

        val PAGES = listOf(
            AwtColor.RED to 200f,
            AwtColor.GREEN to 400f,
            AwtColor.BLUE to 400f,
            AwtColor.MAGENTA to 400f,
            AwtColor.CYAN to 200f,
        )
    }
}
