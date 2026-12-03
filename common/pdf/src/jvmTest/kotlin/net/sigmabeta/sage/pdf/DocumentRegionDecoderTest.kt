package net.sigmabeta.sage.pdf

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import kotlinx.coroutines.test.runTest
import net.sigmabeta.sage.images.PdfSize
import okio.Path
import okio.Path.Companion.toOkioPath
import org.apache.pdfbox.pdmodel.PDDocument
import org.apache.pdfbox.pdmodel.PDPage
import org.apache.pdfbox.pdmodel.PDPageContentStream
import org.apache.pdfbox.pdmodel.common.PDRectangle
import java.awt.Color as AwtColor
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class DocumentRegionDecoderTest {
    private val red = AwtColor(255, 0, 0)
    private val green = AwtColor(0, 255, 0)
    private val blue = AwtColor(0, 0, 255)

    /** Three 200 x 300 pt pages, each filled with one colour. At scale 1 a page is 200 x 300 px. */
    private fun fixturePdf(): Path {
        val file = File.createTempFile("strip", ".pdf").apply { deleteOnExit() }
        PDDocument().use { document ->
            for (colour in listOf(red, green, blue)) {
                val page = PDPage(PDRectangle(PAGE_WIDTH.toFloat(), PAGE_HEIGHT.toFloat()))
                document.addPage(page)
                PDPageContentStream(document, page).use { content ->
                    content.setNonStrokingColor(colour)
                    content.addRect(0f, 0f, PAGE_WIDTH.toFloat(), PAGE_HEIGHT.toFloat())
                    content.fill()
                }
            }
            document.save(file)
        }
        return file.toOkioPath()
    }

    private fun config(pageNumber: Int? = null) = PdfConfigById(
        documentId = 1L,
        pageNumber = pageNumber,
        isAltSelected = false,
        pdfSize = PdfSize.FILL,
    )

    private suspend fun open(scale: Float = 1f): DocumentRegionDecoder {
        val path = fixturePdf()
        return PdfBoxDocumentRegionDecoderFactory(
            fileSource = { PdfFile(path, fromNetwork = false) },
            scale = scale,
        ).open(config())
    }

    private fun ImageBitmap.pixel(x: Int, y: Int): Int {
        val buffer = IntArray(width * height)
        readPixels(buffer)
        return buffer[y * width + x]
    }

    private fun assertColour(expected: AwtColor, actual: Int) {
        val argb = Color(actual)
        assertEquals(1f, argb.alpha, 0.01f, "alpha")
        assertEquals(expected.red / 255f, argb.red, 0.02f, "red")
        assertEquals(expected.green / 255f, argb.green, 0.02f, "green")
        assertEquals(expected.blue / 255f, argb.blue, 0.02f, "blue")
    }

    /** One 200 x 300 pt page with only a small black mark in its top-left corner, like ink on no paper. */
    private fun inkOnlyPdf(): Path {
        val file = File.createTempFile("ink", ".pdf").apply { deleteOnExit() }
        PDDocument().use { document ->
            val page = PDPage(PDRectangle(PAGE_WIDTH.toFloat(), PAGE_HEIGHT.toFloat()))
            document.addPage(page)
            PDPageContentStream(document, page).use { content ->
                content.setNonStrokingColor(AwtColor.BLACK)
                content.addRect(0f, PAGE_HEIGHT - 20f, 20f, 20f)
                content.fill()
            }
            document.save(file)
        }
        return file.toOkioPath()
    }

    @Test
    fun aPageWithoutPaperLeavesItsBlankAreasTransparent() = runTest {
        val path = inkOnlyPdf()
        PdfBoxDocumentRegionDecoderFactory(
            fileSource = { PdfFile(path, fromNetwork = false) },
            scale = 1f,
        ).open(config()).use { decoder ->
            val bitmap = decoder.decodeRegion(IntRect(0, 0, PAGE_WIDTH, PAGE_HEIGHT), sampleSize = 1)

            assertColour(AwtColor.BLACK, bitmap.pixel(5, 5))
            assertEquals(0f, Color(bitmap.pixel(PAGE_WIDTH / 2, PAGE_HEIGHT / 2)).alpha, 0.01f, "blank alpha")
        }
    }

    @Test
    fun layoutIsAllPagesSideBySide() = runTest {
        open().use { decoder ->
            assertEquals(3, decoder.pageCount)
            assertEquals(IntSize(3 * PAGE_WIDTH, PAGE_HEIGHT), decoder.imageSize)
            assertEquals(PAGE_WIDTH / PAGE_HEIGHT.toFloat(), decoder.pageAspectRatio, 0.001f)
        }
    }

    @Test
    fun scaleMultipliesThePageSizeInPoints() = runTest {
        open(scale = 2f).use { decoder ->
            assertEquals(IntSize(3 * PAGE_WIDTH * 2, PAGE_HEIGHT * 2), decoder.imageSize)
        }
    }

    @Test
    fun regionInsideAPageShowsThatPage() = runTest {
        open().use { decoder ->
            val second = decoder.decodeRegion(IntRect(PAGE_WIDTH + 20, 40, PAGE_WIDTH + 60, 80), sampleSize = 1)

            assertEquals(40, second.width)
            assertEquals(40, second.height)
            assertColour(green, second.pixel(0, 0))
            assertColour(green, second.pixel(39, 39))

            val third = decoder.decodeRegion(IntRect(2 * PAGE_WIDTH + 5, 5, 2 * PAGE_WIDTH + 25, 25), sampleSize = 1)
            assertColour(blue, third.pixel(10, 10))
        }
    }

    @Test
    fun regionAcrossAPageBoundaryShowsBothPages() = runTest {
        open().use { decoder ->
            val straddle = decoder.decodeRegion(IntRect(PAGE_WIDTH - 20, 100, PAGE_WIDTH + 20, 140), sampleSize = 1)

            assertEquals(40, straddle.width)
            assertColour(red, straddle.pixel(5, 20))
            assertColour(red, straddle.pixel(19, 20))
            assertColour(green, straddle.pixel(20, 20))
            assertColour(green, straddle.pixel(35, 20))
        }
    }

    @Test
    fun sampleSizeTwoHalvesThePixelsOfTheSameRegion() = runTest {
        open().use { decoder ->
            val region = IntRect(PAGE_WIDTH - 40, 100, PAGE_WIDTH + 40, 180)

            val full = decoder.decodeRegion(region, sampleSize = 1)
            val half = decoder.decodeRegion(region, sampleSize = 2)

            assertEquals(80, full.width)
            assertEquals(80, full.height)
            assertEquals(40, half.width)
            assertEquals(40, half.height)
            assertColour(red, half.pixel(5, 20))
            assertColour(green, half.pixel(35, 20))
        }
    }

    @Test
    fun partsOfTheRegionOutsideTheDocumentAreTransparent() = runTest {
        open().use { decoder ->
            val total = decoder.imageSize
            val corner = IntRect(total.width - 20, total.height - 20, total.width + 20, total.height + 20)
            val bitmap = decoder.decodeRegion(corner, sampleSize = 1)

            assertColour(blue, bitmap.pixel(5, 5))
            assertEquals(0, bitmap.pixel(30, 30) ushr 24)
        }
    }

    @Test
    fun aPageNumberInTheConfigIsRejectedBecauseTheWholeDocumentIsOpened() = runTest {
        val path = fixturePdf()
        val factory = PdfBoxDocumentRegionDecoderFactory(
            fileSource = { PdfFile(path, fromNetwork = false) },
            scale = 1f,
        )

        assertFailsWith<IllegalArgumentException> { factory.open(config(pageNumber = 1)) }
    }

    @Test
    fun aDocumentWithNoPagesIsRejected() = runTest {
        val file = File.createTempFile("empty", ".pdf").apply { deleteOnExit() }
        PDDocument().use { it.save(file) }
        val factory = PdfBoxDocumentRegionDecoderFactory(
            fileSource = { PdfFile(file.toOkioPath(), fromNetwork = false) },
            scale = 1f,
        )

        val error = assertFailsWith<IllegalArgumentException> { factory.open(config()) }
        assertEquals("The document has no pages.", error.message)
    }

    private companion object {
        const val PAGE_WIDTH = 200
        const val PAGE_HEIGHT = 300
    }
}
