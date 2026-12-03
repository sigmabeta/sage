package net.sigmabeta.sage.pdf

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okio.Path
import org.apache.pdfbox.Loader
import org.apache.pdfbox.pdmodel.PDDocument
import org.apache.pdfbox.rendering.PDFRenderer
import java.awt.RenderingHints
import java.awt.geom.AffineTransform
import java.awt.geom.Rectangle2D
import java.awt.image.BufferedImage
import kotlin.math.roundToInt

/** Desktop [DocumentRegionDecoder]: PDFBox draws each Page the region touches into one shared image. */
class PdfBoxDocumentRegionDecoderFactory(
    fileSource: PdfFileSource,
    scale: Float = DEFAULT_SCALE,
    private val dispatcher: CoroutineDispatcher = Dispatchers.Default,
) : DocumentRegionDecoderFactory(fileSource, scale) {
    override suspend fun openFile(path: Path, scale: Float): DocumentRegionDecoder =
        withContext(dispatcher) { PdfBoxDocumentRegionDecoder(path, scale, dispatcher) }
}

internal class PdfBoxDocumentRegionDecoder(
    path: Path,
    private val scale: Float,
    private val dispatcher: CoroutineDispatcher,
) : DocumentRegionDecoder {
    // PDDocument is not thread-safe, so every touch of it holds the mutex.
    private val mutex = Mutex()
    private val document: PDDocument = Loader.loadPDF(path.toFile())
    private val renderer = PDFRenderer(document)
    private val geometry = document.pageGeometry(scale)

    override val pageCount = geometry.pageCount
    override val pageAspectRatio = geometry.pageAspectRatio
    override val imageSize: IntSize = geometry.imageSize

    override suspend fun decodeRegion(region: IntRect, sampleSize: Int): ImageBitmap {
        val size = geometry.outputSize(region, sampleSize)
        val image = BufferedImage(size.width, size.height, BufferedImage.TYPE_INT_ARGB)
        val pages = geometry.pagesIntersecting(region)

        withContext(dispatcher) {
            mutex.withLock {
                val graphics = image.createGraphics()
                try {
                    graphics.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
                    graphics.setRenderingHint(
                        RenderingHints.KEY_INTERPOLATION,
                        RenderingHints.VALUE_INTERPOLATION_BICUBIC,
                    )
                    val original = graphics.transform
                    for (page in pages) {
                        graphics.transform = original
                        graphics.translate(
                            geometry.pageOffsetX(page, region, sampleSize).toDouble(),
                            geometry.pageOffsetY(region, sampleSize).toDouble(),
                        )
                        graphics.clip(
                            Rectangle2D.Float(
                                0f,
                                0f,
                                geometry.pageWidth / sampleSize.toFloat(),
                                geometry.pageHeight / sampleSize.toFloat(),
                            ),
                        )
                        renderer.renderPageToGraphics(page, graphics, scale / sampleSize)
                        graphics.transform = AffineTransform(original)
                        graphics.clip = null
                    }
                } finally {
                    graphics.dispose()
                }
            }
        }

        return image.toComposeImageBitmap()
    }

    override fun close() {
        // Waiting for the lock here would need a coroutine; closing mid-render is the caller's bug.
        document.close()
    }

    private companion object {
        fun PDDocument.pageGeometry(scale: Float): StripGeometry {
            val box = getPage(0).cropBox
            val rotated = getPage(0).rotation % HALF_TURN != 0
            val widthPts = if (rotated) box.height else box.width
            val heightPts = if (rotated) box.width else box.height
            return StripGeometry(
                pageCount = numberOfPages,
                pageWidth = (widthPts * scale).roundToInt(),
                pageHeight = (heightPts * scale).roundToInt(),
            )
        }

        const val HALF_TURN = 180
    }
}
