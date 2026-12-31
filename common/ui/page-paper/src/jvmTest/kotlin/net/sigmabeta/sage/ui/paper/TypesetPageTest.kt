package net.sigmabeta.sage.ui.paper

import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import kotlinx.coroutines.test.runTest
import net.sigmabeta.sage.testing.setUpSkiko
import net.sigmabeta.sage.ui.paper.ScanFixtures.page
import org.apache.pdfbox.pdmodel.PDPageContentStream
import org.apache.pdfbox.pdmodel.font.PDType1Font
import org.apache.pdfbox.pdmodel.font.Standard14Fonts
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import java.awt.Color as AwtColor

/**
 * A typeset Page, ink on a transparent background, is shown pixel for pixel as the colour matrix this
 * module started from showed it. [reference] is a frozen copy of that code: don't update it.
 */
class TypesetPageTest {
    @BeforeTest
    fun setUp() = setUpSkiko()

    private val sheets = mapOf(
        PagePaper.LIGHT to (Color.Black to Color.White),
        PagePaper.DARK to (Color.White to Color.Black),
        PagePaper.GENTLE to (Color.Black to Color(0xFFF1E6C8)),
    )

    private fun reference(ink: ImageBitmap, paper: PagePaper): ImageBitmap {
        val (content, sheet) = sheets.getValue(paper)
        val matrix = floatArrayOf(
            sheet.red - content.red, 0f, 0f, 0f, content.red * 255f,
            0f, sheet.green - content.green, 0f, 0f, content.green * 255f,
            0f, 0f, sheet.blue - content.blue, 0f, content.blue * 255f,
            0f, 0f, 0f, 1f, 0f,
        )
        val filter = if (paper == PagePaper.LIGHT) null else ColorFilter.colorMatrix(ColorMatrix(matrix))
        val tile = ImageBitmap(ink.width, ink.height)
        Canvas(tile).apply {
            drawRect(
                Rect(0f, 0f, ink.width.toFloat(), ink.height.toFloat()),
                Paint().apply { color = sheet },
            )
            drawImageRect(
                image = ink,
                dstOffset = IntOffset.Zero,
                dstSize = IntSize(ink.width, ink.height),
                paint = Paint().apply { colorFilter = filter },
            )
        }
        return tile
    }

    /** Black, coloured and pale ink, with a pale grey panel over a tenth of the Page. */
    private fun decoratedScore(content: PDPageContentStream) {
        ScanFixtures.typesetScore(content)
        for ((i, colour) in listOf(AwtColor.RED, AwtColor(40, 90, 200), AwtColor(235, 235, 220)).withIndex()) {
            content.setNonStrokingColor(colour)
            content.addRect(60f + i * 170f, 20f, 150f, 38f)
            content.fill()
        }
        content.setNonStrokingColor(AwtColor(225, 225, 225))
        content.addRect(200f, 300f, 220f, 220f)
        content.fill()
    }

    /** The same on a white background of its own, with small print and pale panels: some light, some at the edge. */
    private fun scoreOnWhite(content: PDPageContentStream) {
        content.setNonStrokingColor(AwtColor.WHITE)
        content.addRect(0f, 0f, ScanFixtures.PAGE_WIDTH, ScanFixtures.PAGE_HEIGHT)
        content.fill()
        for ((i, level) in listOf(250, 245, 240).withIndex()) {
            content.setNonStrokingColor(AwtColor(level, level, level))
            content.addRect(0f, 560f - i * 60f, 190f, 45f)
            content.fill()
        }
        decoratedScore(content)
        content.setNonStrokingColor(AwtColor.BLACK)
        content.setFont(PDType1Font(Standard14Fonts.FontName.TIMES_ROMAN), 6f)
        for (line in 0 until 28) {
            content.beginText()
            content.newLineAtOffset(430f, 520f - line * 7f)
            content.showText("Small print, set solid, line $line of the words to the song")
            content.endText()
        }
    }

    private suspend fun assertUnchanged(region: IntRect, sampleSize: Int, vararg pages: (PDPageContentStream) -> Unit) {
        val path = ScanFixtures.document { document -> pages.forEach { document.page(it) } }
        ScanFixtures.source(path).open(ScanFixtures.config).use { plain ->
            val ink = plain.decodeRegion(region, sampleSize)
            for (paper in PagePaper.entries) {
                val shown = PagePaperDecoder(plain, paper).decodeRegion(region, sampleSize)
                assertContentEquals(reference(ink, paper).pixels(), shown.pixels(), "$paper at $sampleSize")
            }
        }
    }

    @Test
    fun aWholePageIsUnchanged() = runTest {
        for (sampleSize in listOf(2, 4, 8)) {
            assertUnchanged(IntRect(0, 0, 2448, 3168), sampleSize, ::decoratedScore)
            assertUnchanged(IntRect(0, 0, 2448, 3168), sampleSize, ::scoreOnWhite)
        }
    }

    @Test
    fun aSharpTileIsUnchanged() = runTest {
        assertUnchanged(IntRect(512, 1024, 1024, 1536), 1, ::decoratedScore)
        assertUnchanged(IntRect(512, 1024, 1024, 1536), 1, ::scoreOnWhite)
    }

    @Test
    fun aTileAcrossTwoPagesAndPastTheirEndIsUnchanged() = runTest {
        assertUnchanged(IntRect(2048, 2048, 4096, 4096), 4, ScanFixtures::typesetScore, ::decoratedScore)
    }

    @Test
    fun aSinglePageImageIsUnchanged() = runTest {
        for (score in listOf(::decoratedScore, ::scoreOnWhite)) {
            val path = ScanFixtures.document { it.page(score) }
            ScanFixtures.source(path).open(ScanFixtures.config).use { plain ->
                for (sampleSize in listOf(8, 16, 32, 64)) {
                    val ink = plain.decodeRegion(IntRect(0, 0, 2448, 3168), sampleSize)
                    for (paper in PagePaper.entries) {
                        val case = "${score.name}, $paper at $sampleSize"
                        assertContentEquals(reference(ink, paper).pixels(), ink.onPaper(paper).pixels(), case)
                    }
                }
            }
        }
    }
}
