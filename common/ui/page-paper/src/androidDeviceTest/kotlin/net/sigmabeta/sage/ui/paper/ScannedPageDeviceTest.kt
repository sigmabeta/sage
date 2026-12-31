package net.sigmabeta.sage.ui.paper

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.pdf.PdfDocument
import android.util.Log
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.IntRect
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import net.sigmabeta.sage.images.PdfSize
import net.sigmabeta.sage.logging.BasicHatchet
import net.sigmabeta.sage.pdf.DocumentRegionDecoder
import net.sigmabeta.sage.pdf.PdfConfigById
import net.sigmabeta.sage.pdf.PdfFile
import net.sigmabeta.sage.pdf.PdfRendererDocumentRegionDecoderFactory
import net.sigmabeta.sage.pdf.PdfToBitmapRenderer
import okio.Path
import okio.Path.Companion.toOkioPath
import org.junit.runner.RunWith
import java.io.File
import java.util.Random
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.system.measureNanoTime
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * A made-up grey scan, shaded and noisy with thin lines, through the phone's own `PdfRenderer`: its paper
 * becomes the chosen one and its lines stay. Logs what a tile costs under the tag `PagePaper`.
 */
@RunWith(AndroidJUnit4::class)
class ScannedPageDeviceTest {
    private val config = PdfConfigById(1L, pageNumber = null, isAltSelected = false, pdfSize = PdfSize.FILL)

    /** 200 dots per inch: a Page of paper from 238 down to 200, with a dark line every 40 dots. */
    private fun scan(): Path {
        val random = Random(1L)
        val pixels = IntArray(SCAN_WIDTH * SCAN_HEIGHT) { i ->
            val x = i % SCAN_WIDTH
            val y = i / SCAN_WIDTH
            val paper = BRIGHTEST - SHADE * x / SCAN_WIDTH - SHADE * y / SCAN_HEIGHT
            val ink = if (y % LINE_EVERY < 2 && y > LINE_EVERY) INK else 1f
            val level = (paper * ink + random.nextGaussian().toFloat() * NOISE).roundToInt().coerceAtMost(WHITE)
            Color.rgb(level, level, level)
        }
        val image = Bitmap.createBitmap(pixels, SCAN_WIDTH, SCAN_HEIGHT, Bitmap.Config.ARGB_8888)
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val file = File.createTempFile("scan", ".pdf", context.cacheDir)
        val document = PdfDocument()
        val page = document.startPage(PdfDocument.PageInfo.Builder(PAGE_WIDTH, PAGE_HEIGHT, 1).create())
        page.canvas.drawBitmap(image, null, Rect(0, 0, PAGE_WIDTH, PAGE_HEIGHT), Paint())
        document.finishPage(page)
        file.outputStream().use(document::writeTo)
        document.close()
        return file.toOkioPath()
    }

    private fun open(path: Path): DocumentRegionDecoder = runBlocking {
        PdfRendererDocumentRegionDecoderFactory({ PdfFile(path, fromNetwork = false) }).open(config)
    }

    /** Most of the image is exactly paper-coloured, and every line crosses it. */
    private fun assertOnPaper(shown: ImageBitmap, paper: PagePaper, linesInView: Int) {
        val pixels = IntArray(shown.width * shown.height).also { shown.readPixels(it) }
        val sheet = paper.paperColor.toArgb()
        val isPaper = pixels.count { near(it, sheet, tolerance = 12) } / pixels.size.toFloat()
        assertTrue(isPaper > MOST, "$paper: only $isPaper is paper")
        val column = List(shown.height) { !near(pixels[it * shown.width + shown.width / 2], sheet, tolerance = 40) }
        val lines = column.zipWithNext().count { (above, here) -> !above && here }
        assertTrue(abs(lines - linesInView) <= 1, "$paper: $lines lines, not $linesInView")
    }

    private fun near(argb: Int, other: Int, tolerance: Int) =
        listOf(Color::red, Color::green, Color::blue).all { abs(it(argb) - it(other)) <= tolerance }

    @Test
    fun aGreyScanTakesTheChosenPaper(): Unit = open(scan()).use { plain ->
        for (paper in PagePaper.entries) {
            val shown = runBlocking { PagePaperDecoder(plain, paper).decodeRegion(TILE, sampleSize = 1) }
            assertOnPaper(shown, paper, linesInView = (TILE.height / (LINE_EVERY * TILE_PER_DOT)).roundToInt())
        }
    }

    @Test
    fun aThumbnailOfAScanTakesTheChosenPaper() {
        val path = scan()
        for (paper in PagePaper.entries) {
            val shown = runBlocking {
                PdfToBitmapRenderer(BasicHatchet())
                    .renderToBitmap(path, 0, SCAN_WIDTH / 2, SCAN_HEIGHT / 2, 1f)
                    .asImageBitmap()
                    .onPaper(paper)
            }
            assertOnPaper(shown, paper, linesInView = SCAN_HEIGHT / LINE_EVERY - 1)
        }
    }

    @Test
    fun logsWhatATileCosts(): Unit = open(scan()).use { plain ->
        val shown = PagePaperDecoder(plain, PagePaper.DARK)
        runBlocking {
            val overview = IntRect(0, 0, plain.imageSize.width, plain.imageSize.height)
            shown.decodeRegion(overview, sampleSize = 8)
            val before = List(RUNS) { measureNanoTime { plain.decodeRegion(TILE, 1) } }.sorted()[RUNS / 2]
            val after = List(RUNS) { measureNanoTime { shown.decodeRegion(TILE, 1) } }.sorted()[RUNS / 2]
            Log.i("PagePaper", "512 px tile: decode $before ns, on paper $after ns")
        }
    }

    private companion object {
        const val PAGE_WIDTH = 612
        const val PAGE_HEIGHT = 792
        const val SCAN_WIDTH = 1700
        const val SCAN_HEIGHT = 2200
        const val LINE_EVERY = 40

        const val WHITE = 255

        /** The paper's level at the top left, what it loses across and again down, and its noise. */
        const val BRIGHTEST = 238f
        const val SHADE = 19f
        const val NOISE = 4f
        const val INK = 0.35f

        const val MOST = 0.75f

        /** The decoder's 288 pixels per inch over the scan's 200. */
        const val TILE_PER_DOT = 1.44f
        const val RUNS = 21
        val TILE = IntRect(1024, 1024, 1536, 1536)
    }
}
