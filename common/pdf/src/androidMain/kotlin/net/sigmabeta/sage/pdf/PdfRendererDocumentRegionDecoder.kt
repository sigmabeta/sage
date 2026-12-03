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
) : DocumentRegionDecoderFactory(fileSource, scale) {
    override suspend fun openFile(path: Path, scale: Float): DocumentRegionDecoder =
        withContext(dispatcher) { PdfRendererDocumentRegionDecoder(path, scale, dispatcher) }
}

internal class PdfRendererDocumentRegionDecoder(
    path: Path,
    private val scale: Float,
    private val dispatcher: CoroutineDispatcher,
) : DocumentRegionDecoder {
    private val descriptor = ParcelFileDescriptor.open(path.toFile(), ParcelFileDescriptor.MODE_READ_ONLY)
    private val renderer = PdfRenderer(descriptor)
    private val geometry = renderer.pageGeometry(scale)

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
                for (page in pages) {
                    val matrix = Matrix().apply {
                        postScale(scale / sampleSize, scale / sampleSize)
                        postTranslate(
                            geometry.pageOffsetX(page, region, sampleSize),
                            geometry.pageOffsetY(region, sampleSize),
                        )
                    }
                    renderer.openPage(page).use {
                        it.render(bitmap, null, matrix, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                    }
                }
            }
        }

        return bitmap.asImageBitmap()
    }

    /** Doesn't wait: a render in flight closes the renderer as it ends. */
    override fun close() = lock.close()

    private companion object {
        fun PdfRenderer.pageGeometry(scale: Float): StripGeometry {
            val (widthPts, heightPts) = openPage(0).use { it.width to it.height }
            return StripGeometry(
                pageCount = pageCount,
                pageWidth = (widthPts * scale).roundToInt(),
                pageHeight = (heightPts * scale).roundToInt(),
            )
        }
    }
}
