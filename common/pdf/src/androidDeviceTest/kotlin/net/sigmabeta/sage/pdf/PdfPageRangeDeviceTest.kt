package net.sigmabeta.sage.pdf

import android.graphics.Color
import android.graphics.pdf.PdfDocument
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.test.runTest
import net.sigmabeta.sage.images.PdfSize
import okio.Path.Companion.toOkioPath
import org.junit.runner.RunWith
import java.io.File
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

/** The Android half of `PdfPageRangeTest`: a range of a file's Pages through a real `PdfRenderer`. */
@RunWith(AndroidJUnit4::class)
class PdfPageRangeDeviceTest {
    /** A cover and a back page of 200 x 300 pt, around three 400 x 300 pt Pages, each in its own colour. */
    private val book: File =
        File.createTempFile("book", ".pdf", InstrumentationRegistry.getInstrumentation().targetContext.cacheDir)
            .apply {
                val document = PdfDocument()
                PAGES.forEachIndexed { index, (colour, width) ->
                    val page = document.startPage(PdfDocument.PageInfo.Builder(width, HEIGHT, index + 1).create())
                    page.canvas.drawColor(colour)
                    document.finishPage(page)
                }
                outputStream().use { document.writeTo(it) }
                document.close()
            }

    @AfterTest
    fun deleteBook() {
        book.delete()
    }

    private suspend fun open(range: PdfPageRange?): DocumentRegionDecoder =
        PdfRendererDocumentRegionDecoderFactory(
            fileSource = { PdfFile(book.toOkioPath(), fromNetwork = false) },
            scale = 1f,
        ).open(
            PdfConfigById(
                documentId = 1L,
                pageNumber = null,
                isAltSelected = false,
                pdfSize = PdfSize.FILL,
                pageRange = range,
            ),
        )

    private fun ImageBitmap.colourAt(x: Int, y: Int): Int = asAndroidBitmap().getPixel(x, y)

    /** The colour in the middle of each Page of the strip, for a range that starts on a wide Page. */
    private suspend fun DocumentRegionDecoder.pageColours(): List<Int> {
        val strip = decodeRegion(IntRect(0, 0, imageSize.width, imageSize.height), sampleSize = 1)
        return (0 until pageCount).map { strip.colourAt(it * WIDE + WIDE / 2, HEIGHT / 2) }
    }

    @Test
    fun aRangeIsADocumentOfItsOwnPagesShapedByItsFirst() = runTest {
        open(PdfPageRange(first = 1, last = 2)).use { decoder ->
            assertEquals(2, decoder.pageCount)
            assertEquals(IntSize(2 * WIDE, HEIGHT), decoder.imageSize)
            assertEquals(WIDE / HEIGHT.toFloat(), decoder.pageAspectRatio, TOLERANCE)
            assertEquals(listOf(Color.GREEN, Color.BLUE), decoder.pageColours())
        }
    }

    @Test
    fun nothingEitherSideOfARangeIsShown() = runTest {
        open(PdfPageRange(first = 1, last = 2)).use { decoder ->
            val before = decoder.decodeRegion(IntRect(-NARROW, 0, 0, HEIGHT), sampleSize = 1)
            val after = decoder.decodeRegion(IntRect(2 * WIDE, 0, 2 * WIDE + NARROW, HEIGHT), sampleSize = 1)

            assertEquals(Color.TRANSPARENT, before.colourAt(NARROW / 2, HEIGHT / 2))
            assertEquals(Color.TRANSPARENT, after.colourAt(NARROW / 2, HEIGHT / 2))
        }
    }

    @Test
    fun overlappingRangesOfOneFileAreOpenAtOnce() = runTest {
        open(PdfPageRange(first = 1, last = 2)).use { earlier ->
            open(PdfPageRange(first = 2, last = 3)).use { later ->
                assertEquals(listOf(Color.GREEN, Color.BLUE), earlier.pageColours())
                assertEquals(listOf(Color.BLUE, Color.MAGENTA), later.pageColours())
            }
        }
    }

    @Test
    fun withoutARangeEveryPageIsShown() = runTest {
        open(range = null).use { decoder ->
            assertEquals(PAGES.size, decoder.pageCount)
            assertEquals(IntSize(PAGES.size * NARROW, HEIGHT), decoder.imageSize)
        }
    }

    @Test
    fun aRangeThatIsNotWhollyInTheFileFailsAndLeavesNoFileOpen() = runTest {
        val ranges = listOf(
            PdfPageRange(first = 3, last = 5),
            PdfPageRange(first = 5, last = 5),
            PdfPageRange(first = 2, last = 1),
            PdfPageRange(first = -1, last = 1),
        )
        for (range in ranges) {
            assertFailsWith<IllegalArgumentException>("$range") { open(range).close() }
            assertEquals(0, openBooks(), "$range left the file open")
        }
    }

    /** How many of this process's file descriptors are [book]. */
    private fun openBooks(): Int = File("/proc/self/fd").listFiles().orEmpty()
        .count { runCatching { it.canonicalPath }.getOrNull() == book.canonicalPath }

    private companion object {
        const val HEIGHT = 300
        const val NARROW = 200
        const val WIDE = 400
        const val TOLERANCE = 0.001f

        val PAGES = listOf(
            Color.RED to NARROW,
            Color.GREEN to WIDE,
            Color.BLUE to WIDE,
            Color.MAGENTA to WIDE,
            Color.CYAN to NARROW,
        )
    }
}
