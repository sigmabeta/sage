package net.sigmabeta.sage.pdf

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.runTest
import net.sigmabeta.sage.images.PdfSize
import okio.Path.Companion.toOkioPath
import org.apache.pdfbox.Loader
import org.apache.pdfbox.cos.COSName
import org.apache.pdfbox.cos.COSObject
import org.apache.pdfbox.cos.COSObjectKey
import org.apache.pdfbox.pdmodel.PDDocument
import org.apache.pdfbox.pdmodel.PDPage
import org.apache.pdfbox.pdmodel.PDPageContentStream
import org.apache.pdfbox.pdmodel.common.PDRectangle
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue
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

    @Test
    fun `a range that isn't wholly in the file fails to open and leaves no file open`() = runTest {
        val ranges = listOf(
            PdfPageRange(first = 3, last = 5),
            PdfPageRange(first = 5, last = 5),
            PdfPageRange(first = 2, last = 1),
            PdfPageRange(first = -1, last = 1),
            PdfPageRange(first = -2, last = -1),
            PdfPageRange(first = 0, last = Int.MAX_VALUE),
        )
        for (range in ranges) {
            val document = Loader.loadPDF(book)

            val failure = assertFailsWith<IllegalArgumentException>("$range") {
                PdfBoxDocumentRegionDecoder.over(document, scale = 1f, range, Dispatchers.Default).close()
            }

            assertEquals("Pages ${range.first} to ${range.last} aren't in a file of 5 Pages.", failure.message)
            assertTrue(document.document.isClosed, "$range left the file open")
            // The same failure reaches a caller of the factory.
            assertFailsWith<IllegalArgumentException>("$range") { open(range).close() }
        }
    }

    @Test
    fun `the whole file as a range is the same as no range`() = runTest {
        open(PdfPageRange(first = 0, last = 4)).use { ranged ->
            open(range = null).use { whole ->
                assertEquals(whole.pageCount, ranged.pageCount)
                assertEquals(whole.imageSize, ranged.imageSize)
                assertEquals(whole.pageColours(pageWidth = 200), ranged.pageColours(pageWidth = 200))
            }
        }
    }

    @Test
    fun `overlapping ranges of one file are open at once, each with its own Pages`() = runTest {
        open(PdfPageRange(first = 1, last = 2)).use { earlier ->
            open(PdfPageRange(first = 2, last = 3)).use { later ->
                assertEquals(listOf(AwtColor.GREEN, AwtColor.BLUE), earlier.pageColours(pageWidth = 400))
                assertEquals(listOf(AwtColor.BLUE, AwtColor.MAGENTA), later.pageColours(pageWidth = 400))
            }
        }
    }

    @Test
    fun `only the range's Pages are ever read, and none of them to open it`() = runTest {
        val document = Loader.loadPDF(book)
        val range = PdfPageRange(first = 1, last = 2)
        PdfBoxDocumentRegionDecoder.over(document, scale = 1f, range, Dispatchers.Default).use { decoder ->
            assertEquals(emptyList(), document.pagesRead(), "after opening")

            // Well past both ends of the strip.
            decoder.decodeRegion(IntRect(-1000, 0, 2000, 300), sampleSize = 1)

            assertEquals(listOf(1, 2), document.pagesRead(), "after decoding everything")
        }
    }

    /** The Pages whose content PDFBox has read from the file: it loads each object when first asked for it. */
    private fun PDDocument.pagesRead(): List<Int> =
        contentKeys.indices.filter { document.getObjectFromPool(contentKeys[it]).isDereferenced }

    /** Where each Page's content is in [book], from a copy of the document no decoder has seen. */
    private val contentKeys: List<COSObjectKey> by lazy {
        Loader.loadPDF(book).use { document ->
            document.pages.map { (it.cosObject.getItem(COSName.CONTENTS) as COSObject).key }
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
