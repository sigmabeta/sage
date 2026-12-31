package net.sigmabeta.sage.pdf

import androidx.compose.ui.unit.IntRect
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okio.Path.Companion.toOkioPath
import org.apache.pdfbox.pdmodel.PDDocument
import org.apache.pdfbox.pdmodel.PDPage
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class PdfBoxDocumentRegionDecoderCloseTest {
    private fun onePagePdf(): File = File.createTempFile("one", ".pdf").apply {
        deleteOnExit()
        PDDocument().use { document ->
            document.addPage(PDPage())
            document.save(this)
        }
    }

    private val region = IntRect(0, 0, 10, 10)

    @Test
    fun closingMidRenderDoesNotWaitAndClosesTheDocumentWhenTheRenderEnds(): Unit = runBlocking {
        val rendering = CountDownLatch(1)
        val finishRender = CountDownLatch(1)
        val decoder = PdfBoxDocumentRegionDecoder.open(
            path = onePagePdf().toOkioPath(),
            scale = 1f,
            pageRange = null,
            dispatcher = Dispatchers.IO,
            beforeRender = {
                rendering.countDown()
                finishRender.await(WAIT_S, TimeUnit.SECONDS)
            },
        )
        val decode = async(Dispatchers.IO) { decoder.decodeRegion(region, sampleSize = 1) }
        assertTrue(rendering.await(WAIT_S, TimeUnit.SECONDS), "the render started")

        decoder.close()

        assertFalse(decoder.isDocumentClosed, "the render in flight still has its document")
        finishRender.countDown()
        val bitmap = withTimeout(WAIT_S * 1_000) { decode.await() }
        assertEquals(10, bitmap.width)
        assertTrue(decoder.isDocumentClosed, "the render closed the document as it ended")
    }

    @Test
    fun closingWhileIdleClosesAtOnceAndLaterDecodesAreCancelled(): Unit = runBlocking {
        val decoder = PdfBoxDocumentRegionDecoder.open(
            path = onePagePdf().toOkioPath(),
            scale = 1f,
            pageRange = null,
            dispatcher = Dispatchers.IO,
        )

        decoder.close()

        assertTrue(decoder.isDocumentClosed)
        assertFailsWith<CancellationException> { decoder.decodeRegion(region, sampleSize = 1) }
    }

    private companion object {
        const val WAIT_S = 10L
    }
}
