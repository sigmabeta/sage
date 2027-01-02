package net.sigmabeta.sage.pdf

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.unit.IntRect
import kotlinx.coroutines.test.runTest
import net.sigmabeta.sage.images.PdfSize
import okio.Path.Companion.toOkioPath
import org.apache.pdfbox.pdmodel.PDDocument
import org.apache.pdfbox.pdmodel.PDPage
import org.apache.pdfbox.pdmodel.PDPageContentStream
import org.apache.pdfbox.pdmodel.common.PDRectangle
import org.apache.pdfbox.pdmodel.graphics.image.CCITTFactory
import org.apache.pdfbox.pdmodel.graphics.image.JPEGFactory
import java.awt.Color
import java.awt.Font
import java.awt.Graphics2D
import java.awt.geom.Rectangle2D
import java.awt.image.BufferedImage
import java.io.File
import java.io.IOException
import java.util.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The margins all of a PDF's Pages share, looked for through the desktop decoder. */
class FindMarginsTest {
    /** A Page's size and the ink on it, in points from the top left. */
    private class Made(val width: Float, val height: Float, val ink: PDRectangle?)

    private fun pdf(vararg pages: Made): File = File.createTempFile("margins", ".pdf").apply {
        deleteOnExit()
        PDDocument().use { document ->
            pages.forEach { document.add(it) }
            document.save(this)
        }
    }

    private fun PDDocument.add(made: Made) {
        val page = PDPage(PDRectangle(made.width, made.height))
        addPage(page)
        PDPageContentStream(this, page).use { content ->
            made.ink?.let { content.addRect(it.lowerLeftX, made.height - it.upperRightY, it.width, it.height) }
            content.fill()
        }
    }

    /** A black and white scan of a staff and a page number, at [dotsPerPoint]. */
    private fun scannedPdf(dotsPerPoint: Double): File = File.createTempFile("scan", ".pdf").apply {
        deleteOnExit()
        val image = BufferedImage(
            (612 * dotsPerPoint).toInt(),
            (792 * dotsPerPoint).toInt(),
            BufferedImage.TYPE_BYTE_BINARY,
        )
        image.createGraphics().apply {
            color = Color.WHITE
            fillRect(0, 0, image.width, image.height)
            scale(dotsPerPoint, dotsPerPoint)
            color = Color.BLACK
            repeat(5) { fill(Rectangle2D.Double(70.0, 90.0 + it * 6, 470.0, 0.5)) }
            font = Font(Font.SANS_SERIF, Font.PLAIN, 8)
            drawString("1", 300, 750)
            dispose()
        }
        PDDocument().use { document ->
            val page = PDPage(PDRectangle(612f, 792f))
            document.addPage(page)
            PDPageContentStream(document, page).use {
                it.drawImage(CCITTFactory.createFromImage(document, image), 0f, 0f, 612f, 792f)
            }
            document.save(this)
        }
    }

    private fun letter(left: Float, top: Float, right: Float, bottom: Float) =
        Made(612f, 792f, PDRectangle(left, top, right - left, bottom - top))

    private suspend fun open(file: File, range: PdfPageRange? = null, scale: Float = 4f): DocumentRegionDecoder =
        PdfBoxDocumentRegionDecoderFactory({ PdfFile(file.toOkioPath(), fromNetwork = false) }, scale).open(
            PdfConfigById(
                documentId = 1L,
                pageNumber = null,
                isAltSelected = false,
                pdfSize = PdfSize.FILL,
                pageRange = range,
            ),
        )

    private fun assertNear(expected: PageMargins, actual: PageMargins) {
        val sides = listOf<(PageMargins) -> Float>({ it.left }, { it.top }, { it.right }, { it.bottom })
        for (side in sides) {
            assertTrue(side(actual) in side(expected) - 0.025f..side(expected), "$actual is not just within $expected")
        }
    }

    @Test
    fun `every Page limits the trim and a blank one does not`() = runTest {
        val file = pdf(letter(61f, 200f, 500f, 700f), Made(612f, 792f, null), letter(100f, 80f, 551f, 600f))
        open(file).use {
            assertNear(PageMargins(61 / 612f, 80 / 792f, 61 / 612f, 92 / 792f), it.findMargins())
        }
    }

    @Test
    fun `thin lines and a page number of a black and white scan are seen at any resolution`() = runTest {
        for (dotsPerInch in listOf(150, 300, 600)) {
            open(scannedPdf(dotsPerPoint = dotsPerInch / 72.0)).use {
                assertNear(PageMargins(70 / 612f, 90 / 792f, 72 / 612f, 42 / 792f), it.findMargins())
            }
        }
    }

    /** A 300 dpi JPEG of a staff on grey paper, as noisy as a cheap scanner's, with [extra] on it. */
    private fun noisyPdf(extra: Graphics2D.() -> Unit = {}): File = File.createTempFile("scan", ".pdf").apply {
        deleteOnExit()
        val dots = 300 / 72.0
        val image = BufferedImage((612 * dots).toInt(), (792 * dots).toInt(), BufferedImage.TYPE_BYTE_GRAY)
        image.createGraphics().apply {
            color = Color(215, 215, 215)
            fillRect(0, 0, image.width, image.height)
            scale(dots, dots)
            color = Color(40, 40, 40)
            repeat(5) { fill(Rectangle2D.Double(70.0, 90.0 + it * 6, 470.0, 0.5)) }
            extra()
            dispose()
        }
        val random = Random(1L)
        val levels = image.raster.getSamples(0, 0, image.width, image.height, 0, null as IntArray?)
        for (i in levels.indices) levels[i] = (levels[i] + random.nextGaussian() * 10).toInt().coerceIn(0, 255)
        image.raster.setSamples(0, 0, image.width, image.height, 0, levels)
        PDDocument().use { document ->
            val page = PDPage(PDRectangle(612f, 792f))
            document.addPage(page)
            PDPageContentStream(document, page).use {
                it.drawImage(JPEGFactory.createFromImage(document, image, 0.6f), 0f, 0f, 612f, 792f)
            }
            document.save(this)
        }
    }

    @Test
    fun `a noisy scan is trimmed and a pencilled line on it is seen`() = runTest {
        val staff = PageMargins(70 / 612f, 90 / 792f, 72 / 612f, 677 / 792f)
        open(noisyPdf()).use { assertEquals(staff.left, it.findMargins().left, 0.025f) }

        val marked = noisyPdf {
            color = Color(108, 108, 108)
            fill(Rectangle2D.Double(200.0, 749.8, 60.0, 0.4))
        }
        open(marked).use { assertNear(staff.copy(bottom = 42 / 792f), it.findMargins()) }
    }

    @Test
    fun `the margins are the same at any scale of the decoder`() = runTest {
        val file = pdf(letter(61f, 80f, 500f, 700f))
        val found = listOf(2f, 4f, 6f).map { scale -> open(file, scale = scale).use { it.findMargins() } }
        found.forEach { assertNear(PageMargins(61 / 612f, 80 / 792f, 112 / 612f, 92 / 792f), it) }
    }

    @Test
    fun `a wide Page among tall ones keeps the edge it is cut off at`() = runTest {
        val file = pdf(letter(61f, 80f, 500f, 700f), Made(792f, 612f, PDRectangle(50f, 50f, 700f, 500f)))
        open(file).use { assertEquals(0f, it.findMargins().right) }
    }

    @Test
    fun `only the Pages of a range are looked at`() = runTest {
        val file = pdf(letter(0f, 0f, 612f, 792f), letter(61f, 80f, 551f, 700f), letter(0f, 0f, 612f, 792f))
        open(file, PdfPageRange(1, 1)).use {
            assertNear(PageMargins(61 / 612f, 80 / 792f, 61 / 612f, 92 / 792f), it.findMargins())
        }
    }

    @Test
    fun `a Page that cannot be read does not count`() = runTest {
        val file = pdf(letter(61f, 80f, 551f, 700f), letter(61f, 80f, 551f, 700f))
        open(file).use { whole ->
            val broken = object : DocumentRegionDecoder by whole {
                override val original get() = this
                override suspend fun decodeRegion(region: IntRect, sampleSize: Int): ImageBitmap {
                    if (region.left > 0) throw IOException("broken Page")
                    return whole.decodeRegion(region, sampleSize)
                }
            }
            assertEquals(whole.findMargins(), broken.findMargins())
        }
    }

    @Test
    fun `it stops once nothing can be trimmed`() = runTest {
        val full = letter(0f, 0f, 612f, 792f)
        open(pdf(full, full, full)).use { decoder ->
            var looks = 0
            val margins = decoder.findMargins { look ->
                looks++
                look()
            }
            assertEquals(PageMargins.None, margins)
            assertEquals(1, looks)
        }
    }

    @Test
    fun `a wrapper that recolours is seen through`() = runTest {
        open(pdf(letter(61f, 80f, 551f, 700f))).use { plain ->
            val dark = object : DocumentRegionDecoder by plain {
                override suspend fun decodeRegion(region: IntRect, sampleSize: Int) = error("the recoloured Page")
            }
            assertEquals(plain.findMargins(), dark.findMargins())
        }
    }
}
