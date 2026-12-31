package net.sigmabeta.sage.pdf

import android.graphics.Bitmap
import android.graphics.Matrix
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.core.graphics.createBitmap
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okio.Path
import kotlin.math.roundToInt

/** Android [DocumentRegionDecoder]: `PdfRenderer` draws each Page the region touches into one bitmap. */
class PdfRendererDocumentRegionDecoderFactory(
    fileSource: PdfFileSource,
    scale: Float = DEFAULT_SCALE,
    private val dispatcher: CoroutineDispatcher = Dispatchers.Default,
    private val trace: PdfRenderTrace = PdfRenderTrace.None,
) : DocumentRegionDecoderFactory(fileSource, scale) {
    override suspend fun openFile(path: Path, scale: Float, pageRange: PdfPageRange?): DocumentRegionDecoder =
        // A decoder opened as the caller is cancelled is closed, not lost.
        openOn(dispatcher) { PdfRendererDocumentRegionDecoder.open(path, scale, pageRange, dispatcher, trace) }
}

internal class PdfRendererDocumentRegionDecoder private constructor(
    private val descriptor: ParcelFileDescriptor,
    private val renderer: PdfRenderer,
    private val geometry: StripGeometry,
    private val scale: Float,
    private val dispatcher: CoroutineDispatcher,
    private val trace: PdfRenderTrace,
) : DocumentRegionDecoder {

    // PdfRenderer allows one open page at a time, so every page access holds the lock. Closing under it
    // avoids "Current page not closed".
    private val lock = RenderLock {
        renderer.close()
        descriptor.close()
    }

    override val pageCount = geometry.pageCount
    override val pageAspectRatio = geometry.pageAspectRatio
    override val imageSize: IntSize = geometry.imageSize

    override suspend fun decodeRegion(region: IntRect, sampleSize: Int): ImageBitmap {
        val size = geometry.outputSize(region, sampleSize)
        // ARGB_8888 starts fully transparent, which is what areas outside the document must be.
        val bitmap = createBitmap(size.width, size.height, Bitmap.Config.ARGB_8888)
        val pages = geometry.pagesIntersecting(region)

        withContext(dispatcher) {
            lock.withRender {
                // A region outside the document renders nothing; a zero-length section would only add noise.
                if (pages.isEmpty()) return@withRender
                // Nothing in the loop suspends, so one section covers every Page the region touches.
                trace.around {
                    for (page in pages) {
                        val matrix = Matrix().apply {
                            postScale(scale / sampleSize, scale / sampleSize)
                            postTranslate(
                                geometry.pageOffsetX(page, region, sampleSize),
                                geometry.pageOffsetY(region, sampleSize),
                            )
                        }
                        renderer.openPage(geometry.filePage(page)).use {
                            it.render(bitmap, null, matrix, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                        }
                    }
                }
            }
        }

        return bitmap.asImageBitmap()
    }

    /** Doesn't wait: a render in flight closes the renderer as it ends. */
    override fun close() = lock.close()

    companion object {
        /** Opens [path], blocking; call it off the main thread. Nothing stays open if it throws. */
        fun open(
            path: Path,
            scale: Float,
            pageRange: PdfPageRange?,
            dispatcher: CoroutineDispatcher,
            trace: PdfRenderTrace,
        ): PdfRendererDocumentRegionDecoder {
            val descriptor = ParcelFileDescriptor.open(path.toFile(), ParcelFileDescriptor.MODE_READ_ONLY)
            var renderer: PdfRenderer? = null
            try {
                renderer = PdfRenderer(descriptor)
                val geometry = renderer.pageGeometry(scale, pageRange)
                return PdfRendererDocumentRegionDecoder(
                    descriptor,
                    renderer,
                    geometry,
                    scale,
                    dispatcher,
                    trace,
                )
            } catch (@Suppress("TooGenericExceptionCaught") failure: Throwable) {
                renderer?.close()
                descriptor.close()
                throw failure
            }
        }

        private fun PdfRenderer.pageGeometry(scale: Float, pageRange: PdfPageRange?): StripGeometry {
            val filePages = pageRange.pagesOf(pageCount)
            val (widthPts, heightPts) = openPage(filePages.first).use { it.width to it.height }
            return StripGeometry(
                filePages = filePages,
                pageWidth = (widthPts * scale).roundToInt(),
                pageHeight = (heightPts * scale).roundToInt(),
            )
        }
    }
}
