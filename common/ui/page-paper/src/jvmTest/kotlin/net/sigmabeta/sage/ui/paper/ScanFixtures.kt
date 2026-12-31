package net.sigmabeta.sage.ui.paper

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.unit.IntRect
import net.sigmabeta.sage.images.PdfSize
import net.sigmabeta.sage.pdf.PdfBoxDocumentRegionDecoderFactory
import net.sigmabeta.sage.pdf.PdfConfigById
import net.sigmabeta.sage.pdf.PdfFile
import okio.Path
import okio.Path.Companion.toOkioPath
import org.apache.pdfbox.pdmodel.PDDocument
import org.apache.pdfbox.pdmodel.PDPage
import org.apache.pdfbox.pdmodel.PDPageContentStream
import org.apache.pdfbox.pdmodel.common.PDRectangle
import org.apache.pdfbox.pdmodel.graphics.image.CCITTFactory
import org.apache.pdfbox.pdmodel.graphics.image.JPEGFactory
import org.apache.pdfbox.pdmodel.graphics.image.PDImageXObject
import java.awt.Color
import java.awt.Graphics2D
import java.awt.image.BufferedImage
import java.io.File
import java.util.Random
import kotlin.math.roundToInt

/**
 * Made-up sheet music as PDFs: scanned (one image over the whole Page) and typeset (ink on a Page with
 * no background). Every Page is US Letter with ten staves at the same places, in PDF points from the
 * top left, so a test can look at a staff line or at a blank patch in any of them.
 */
internal object ScanFixtures {
    const val PAGE_WIDTH = 612f
    const val PAGE_HEIGHT = 792f
    const val STAVES = 10
    const val LINES = 5
    const val STAFF_LEFT = 40f
    const val STAFF_RIGHT = 572f

    /** A column with staff lines and nothing on them, in points. */
    const val BARE_COLUMN = 300f

    private const val DOTS_PER_POINT = 300f / 72f
    private const val STAFF_SPACE = 6f

    /** Where a staff line is, in points from the top of the Page. */
    fun lineY(staff: Int, line: Int): Float = 90f + staff * 68f + line * STAFF_SPACE

    /** The middle of the blank band under [staff], in points from the top of the Page. */
    fun blankY(staff: Int): Float = lineY(staff, LINES - 1) + 22f

    /** Clean 1-bit black and white, as a fax or a tidied scan. */
    fun blackAndWhite(): BufferedImage =
        BufferedImage(dots(PAGE_WIDTH), dots(PAGE_HEIGHT), BufferedImage.TYPE_BYTE_BINARY).apply {
            drawWith { drawScore(it, Color.BLACK, Color.BLACK) }
        }

    /** What a scanner makes of white paper: 255 over most of it, darker towards what it lists. */
    enum class Shading { EDGES, BINDING }

    /**
     * 8-bit grey whose paper is plain white in the middle: [shading] darkens it by 40 levels towards all four
     * edges, or by 60 along the binding only. [noise] is in levels; 0 is a scan smoothed by its software.
     */
    fun whiteCentred(shading: Shading, noise: Float): BufferedImage = greyScan(noise, inked = true) { across, down ->
        val toEdge = minOf(across, 1f - across, down, 1f - down)
        when (shading) {
            Shading.EDGES -> 262f - 47f * (1f - toEdge / 0.2f).coerceAtLeast(0f)
            Shading.BINDING -> 262f - 67f * (1f - across / 0.12f).coerceAtLeast(0f)
        }
    }

    /**
     * 8-bit grey: paper from 238 at the top left down to about 200 at the bottom right, a darker band
     * along the binding, noise, and staff lines that are faint in the lower half.
     */
    fun grey(inked: Boolean = true): BufferedImage = greyScan(noise = 4f, inked) { across, down ->
        val binding = 25f * (1f - across * PAGE_WIDTH * DOTS_PER_POINT / 150f).coerceAtLeast(0f)
        238f - 19f * across - 19f * down - binding
    }

    private fun greyScan(noise: Float, inked: Boolean, paperAt: (Float, Float) -> Float): BufferedImage {
        val random = Random(1L)
        val image = BufferedImage(dots(PAGE_WIDTH), dots(PAGE_HEIGHT), BufferedImage.TYPE_BYTE_GRAY)
        val ink = BufferedImage(image.width, image.height, BufferedImage.TYPE_BYTE_GRAY)
        ink.drawWith { if (inked) drawScore(it, Color(45, 45, 45), Color(115, 115, 115)) }
        for (y in 0 until image.height) {
            for (x in 0 until image.width) {
                val paper = paperAt(x / image.width.toFloat(), y / image.height.toFloat())
                val covered = ink.raster.getSample(x, y, 0) / 255f
                val level = paper * covered + (1f - covered) * 30f + random.nextGaussian().toFloat() * noise
                image.raster.setSample(x, y, 0, level.roundToInt().coerceIn(0, 255))
            }
        }
        return image
    }

    /** One Page per image, each covering its whole Page; a null is a typeset Page. */
    fun pdf(vararg pages: BufferedImage?): Path = document { document ->
        for (image in pages) {
            document.page { content ->
                if (image == null) {
                    typesetScore(content)
                } else {
                    content.drawImage(document.embed(image), 0f, 0f, PAGE_WIDTH, PAGE_HEIGHT)
                }
            }
        }
    }

    /** Runs [draw] over each of one document's Pages. */
    fun document(write: (PDDocument) -> Unit): Path {
        val file = File.createTempFile("score", ".pdf").apply { deleteOnExit() }
        PDDocument().use { document ->
            write(document)
            document.save(file)
        }
        return file.toOkioPath()
    }

    fun PDDocument.page(draw: (PDPageContentStream) -> Unit) {
        val page = PDPage(PDRectangle(PAGE_WIDTH, PAGE_HEIGHT))
        addPage(page)
        PDPageContentStream(this, page).use(draw)
    }

    fun PDDocument.embed(image: BufferedImage): PDImageXObject =
        if (image.type == BufferedImage.TYPE_BYTE_BINARY) {
            CCITTFactory.createFromImage(this, image)
        } else {
            JPEGFactory.createFromImage(this, image, 0.85f)
        }

    /** The same staves as black vector ink on a Page with nothing behind them. */
    fun typesetScore(content: PDPageContentStream) {
        content.setNonStrokingColor(Color.BLACK)
        for (staff in 0 until STAVES) {
            for (line in 0 until LINES) {
                content.addRect(STAFF_LEFT, PAGE_HEIGHT - lineY(staff, line), STAFF_RIGHT - STAFF_LEFT, 0.6f)
            }
            for (note in 0 until 6) content.addRect(70f + note * 36f, PAGE_HEIGHT - lineY(staff, 3), 7f, 5f)
        }
        content.fill()
    }

    fun source(path: Path, scale: Float = 4f) =
        PdfBoxDocumentRegionDecoderFactory(fileSource = { PdfFile(path, fromNetwork = false) }, scale)

    /** [page] rendered whole, [height] pixels high, as a thumbnail is. */
    suspend fun thumbnail(page: BufferedImage?, height: Int): ImageBitmap =
        source(pdf(page), scale = height / PAGE_HEIGHT).open(config).use {
            it.decodeRegion(IntRect(0, 0, it.imageSize.width, it.imageSize.height), sampleSize = 1)
        }

    val config = PdfConfigById(documentId = 1L, pageNumber = null, isAltSelected = false, pdfSize = PdfSize.FILL)

    private fun dots(points: Float) = (points * DOTS_PER_POINT).roundToInt()

    private fun BufferedImage.drawWith(draw: (Graphics2D) -> Unit) {
        val graphics = createGraphics()
        graphics.color = Color.WHITE
        graphics.fillRect(0, 0, width, height)
        draw(graphics)
        graphics.dispose()
    }

    private fun drawScore(graphics: Graphics2D, ink: Color, faintInk: Color) {
        for (staff in 0 until STAVES) {
            graphics.color = if (staff < STAVES / 2) ink else faintInk
            for (line in 0 until LINES) {
                graphics.fillRect(dots(STAFF_LEFT), dots(lineY(staff, line)), dots(STAFF_RIGHT - STAFF_LEFT), 2)
            }
            graphics.color = ink
            for (note in 0 until 6) {
                val x = dots(70f + note * 36f)
                graphics.fillOval(x, dots(lineY(staff, 2)), dots(7.5f), dots(6f))
                graphics.fillRect(x, dots(lineY(staff, 2)) + 10, 3, dots(18f))
            }
        }
    }
}
