package net.sigmabeta.sage.pdf

import android.graphics.Bitmap
import android.graphics.Matrix
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import androidx.core.graphics.createBitmap
import net.sigmabeta.sage.logging.Hatchet
import okio.Path
import kotlin.system.measureTimeMillis

@Suppress("MagicNumber")
class PdfToBitmapRenderer(
    private val hatchet: Hatchet,
    private val trace: PdfRenderTrace = PdfRenderTrace.None,
    private val failureHandler: PdfRenderFailureHandler = PdfRenderFailureHandler.None,
) : BitmapRenderer {
    private var smallBitmap: Bitmap? = null
    private var fileDescriptor: ParcelFileDescriptor? = null
    private var pdfPath: String? = null
    private var pdfRenderer: PdfRenderer? = null

    // Nothing in the render suspends, so the section begins and ends on one thread.
    override suspend fun renderToBitmap(
        pdfFile: Path?,
        pageNumber: Int,
        width: Int,
        height: Int,
        zoom: Float,
    ): Bitmap = trace.around {
        renderPage(pdfFile, pageNumber, width, height, zoom)
    }

    @Suppress("TooGenericExceptionCaught")
    private fun renderPage(
        pdfFile: Path?,
        pageNumber: Int,
        width: Int,
        height: Int,
        zoom: Float,
    ): Bitmap {
        requireNotNull(pdfFile) { "PDF files cannot be null in the actual implementation." }

        if (smallBitmap?.isRecycled == false) {
            hatchet.v("Recycling old bitmap.")
            smallBitmap?.recycle()
            smallBitmap = null
        }

        try {
            var resultBitmap: Bitmap
            val renderProcessTime = measureTimeMillis {
                hatchet.d("Generating sheet bitmap for page $pageNumber of file $pdfFile ")

                val localPdfRenderer = if (pdfPath == pdfFile.toString()) {
                    requireNotNull(pdfRenderer) { "PDF renderer should not be null, but somehow is?" }
                } else {
                    closeRenderer()

                    pdfPath = pdfFile.toString()
                    val descriptor = ParcelFileDescriptor.open(
                        pdfFile.toFile(),
                        ParcelFileDescriptor.MODE_READ_ONLY
                    )

                    val newRenderer = PdfRenderer(descriptor)

                    pdfRenderer = newRenderer
                    fileDescriptor = descriptor

                    newRenderer
                }

                require(pageNumber < localPdfRenderer.pageCount) {
                    "PDF only has ${localPdfRenderer.pageCount} pages, can't render page $pageNumber."
                }

                val largeBitmap = createBitmap(
                    localPdfRenderer,
                    pageNumber,
                    width,
                    height,
                    zoom,
                )

                resultBitmap = largeBitmap.shrinkToInk()
                smallBitmap = resultBitmap

                hatchet.v("Result bitmap size: ${resultBitmap.byteCount / 1_024 / 1_024f} MiB.")

                closeRenderer()
            }

            hatchet.v("Full PDF process took $renderProcessTime ms.")
            return resultBitmap
        } catch (ex: Exception) {
            hatchet.e("Failed to read PDF: ${ex.message}")
            failureHandler.onRenderFailed(pdfFile, ex)
            throw ex
        }
    }

    /**
     * A typeset Page is ink on nothing, so its coverage alone, at a quarter of the memory, is enough. A
     * Page that brings its own paper, as a scan does, would be one flat box that way: it keeps its colours.
     */
    private fun Bitmap.shrinkToInk(): Bitmap {
        val rows = 0 until height step maxOf(1, height / SAMPLED_ROWS)
        val sample = IntArray(rows.count() * width)
        rows.forEachIndexed { i, y -> getPixels(sample, i * width, width, 0, y, width, 1) }
        if (hasOwnPaper(sample)) return this
        return copy(Bitmap.Config.ALPHA_8, false).also { recycle() }
    }

    private fun createBitmap(
        pdfRenderer: PdfRenderer,
        pageNumber: Int,
        maxWidth: Int,
        maxHeight: Int,
        zoom: Float,
    ): Bitmap {
        val newBitmap: Bitmap
        val openPage = pdfRenderer.openPage(pageNumber)

        val pdfRenderTime = measureTimeMillis {
            openPage
                .use { currentPage ->
                    val bitmapSize = computePageBitmapSize(
                        maxWidth,
                        maxHeight,
                        currentPage.width,
                        currentPage.height,
                        zoom,
                    )
                    hatchet.v("Bitmap page dimensions: ${bitmapSize.width} x ${bitmapSize.height}")

                    newBitmap = createBitmap(bitmapSize.width, bitmapSize.height, Bitmap.Config.ARGB_8888)

                    val transformMatrix = defaultTransformMatrix(bitmapSize.scalingFactor)

                    currentPage.render(
                        newBitmap,
                        null,
                        transformMatrix,
                        PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY
                    )
                }
        }
        hatchet.v("PDF page rendering took $pdfRenderTime ms.")
        return newBitmap
    }

    private fun defaultTransformMatrix(
        scalingFactor: Float,
    ): Matrix {
        val transformMatrix = Matrix()

        transformMatrix.postScale(
            scalingFactor,
            scalingFactor,
        )

        return transformMatrix
    }

    private fun closeRenderer() {
        pdfRenderer?.let {
            fileDescriptor?.close()
            it.close()
        }
    }

    private companion object {
        /** About how many of a Page's rows are looked at to tell whether it brings its own paper. */
        const val SAMPLED_ROWS = 256
    }
}
