package net.sigmabeta.sage.pdf

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.pdf.PdfDocument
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
import kotlin.test.assertTrue

/** The Android half of `FindMarginsTest`: margins looked for through a real `PdfRenderer`. */
@RunWith(AndroidJUnit4::class)
class FindMarginsDeviceTest {
    private val files = mutableListOf<File>()

    @AfterTest
    fun deleteFiles() = files.forEach { it.delete() }

    private fun pdf(vararg pages: (Canvas) -> Unit): File {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val file = File.createTempFile("margins", ".pdf", context.cacheDir).also { files += it }
        val document = PdfDocument()
        pages.forEachIndexed { index, draw ->
            val page = document.startPage(PdfDocument.PageInfo.Builder(WIDTH, HEIGHT, index + 1).create())
            draw(page.canvas)
            document.finishPage(page)
        }
        file.outputStream().use { document.writeTo(it) }
        document.close()
        return file
    }

    /** Staves from ([LEFT], [TOP]) to ([RIGHT], [BOTTOM]), and a page number at the foot if [numbered]. */
    private fun score(canvas: Canvas, numbered: Boolean = false) {
        val paint = Paint().apply { color = Color.BLACK }
        for (staff in 0 until STAVES) {
            val top = TOP + staff * (BOTTOM - TOP - 25f) / (STAVES - 1)
            for (line in 0 until 5) canvas.drawRect(LEFT, top + line * 6, RIGHT, top + line * 6 + 0.6f, paint)
        }
        paint.textSize = 8f
        if (numbered) canvas.drawText("1", 300f, NUMBER_BASELINE, paint)
    }

    /** A 200 dpi scan on [paper], with a dark edge at the left. */
    private fun scan(canvas: Canvas, paper: Int) {
        val dots = 200 / 72f
        val image = Bitmap.createBitmap((WIDTH * dots).toInt(), (HEIGHT * dots).toInt(), Bitmap.Config.ARGB_8888)
        Canvas(image).apply {
            drawColor(paper)
            drawRect(0f, 0f, 12 * dots, image.height.toFloat(), Paint().apply { color = Color.DKGRAY })
            scale(dots, dots)
            score(this)
        }
        canvas.drawBitmap(image, null, Rect(0, 0, WIDTH, HEIGHT), Paint(Paint.FILTER_BITMAP_FLAG))
    }

    private suspend fun find(file: File, range: PdfPageRange? = null): PageMargins =
        PdfRendererDocumentRegionDecoderFactory({ PdfFile(file.toOkioPath(), fromNetwork = false) }).open(
            PdfConfigById(
                documentId = 1L,
                pageNumber = null,
                isAltSelected = false,
                pdfSize = PdfSize.FILL,
                pageRange = range,
            ),
        ).use { it.findMargins() }

    private fun assertJustWithin(actual: PageMargins, bottom: Float = BOTTOM) {
        val spare = listOf(
            LEFT - actual.left * WIDTH,
            TOP - actual.top * HEIGHT,
            (1 - actual.right) * WIDTH - RIGHT,
            (1 - actual.bottom) * HEIGHT - bottom,
        )
        assertTrue(spare.all { it in 5f..16f }, "$spare points are left around the ink")
    }

    @Test
    fun aTypesetPageIsTrimmedToItsInk() = runTest { assertJustWithin(find(pdf({ score(it) }))) }

    @Test
    fun scansAreTrimmedToTheirInk() = runTest {
        listOf(Color.WHITE, Color.rgb(215, 215, 215), Color.rgb(240, 222, 170)).forEach { paper ->
            assertJustWithin(find(pdf({ scan(it, paper) })))
        }
    }

    @Test
    fun aPageNumberOnOnePageLimitsThemAll() = runTest {
        val margins = find(pdf({ score(it) }, { }, { score(it, numbered = true) }))
        assertJustWithin(margins, bottom = NUMBER_BASELINE)
    }

    @Test
    fun onlyThePagesOfARangeAreLookedAt() = runTest {
        val file = pdf({ it.drawColor(Color.BLACK) }, { score(it) })
        assertEquals(PageMargins.None, find(file))
        assertJustWithin(find(file, PdfPageRange(1, 1)))
    }

    private companion object {
        const val WIDTH = 612
        const val HEIGHT = 792
        const val LEFT = 90f
        const val TOP = 100f
        const val RIGHT = 520f
        const val BOTTOM = 690.6f
        const val STAVES = 8
        const val NUMBER_BASELINE = 760f
    }
}
