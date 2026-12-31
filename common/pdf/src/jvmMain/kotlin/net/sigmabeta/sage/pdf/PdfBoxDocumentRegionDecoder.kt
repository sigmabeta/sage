package net.sigmabeta.sage.pdf

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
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
    override suspend fun openFile(path: Path, scale: Float, pageRange: PdfPageRange?): DocumentRegionDecoder =
        // A decoder opened as the caller is cancelled is closed, not lost.
        openOn(dispatcher) { PdfBoxDocumentRegionDecoder.open(path, scale, pageRange, dispatcher) }
}

/**
 * @param beforeRender runs under the lock before each render; a test seam for pausing mid-render.
 */
internal class PdfBoxDocumentRegionDecoder private constructor(
    private val document: PDDocument,
    private val geometry: StripGeometry,
    private val scale: Float,
    private val dispatcher: CoroutineDispatcher,
    private val beforeRender: () -> Unit,
) : DocumentRegionDecoder {
    // PDDocument is not thread-safe, so every touch of it holds the lock.
    private val lock = RenderLock(release = document::close)
    private val renderer = PDFRenderer(document)

    /** True once the document is closed. */
    val isDocumentClosed: Boolean get() = document.document.isClosed

    override val pageCount = geometry.pageCount
    override val pageAspectRatio = geometry.pageAspectRatio
    override val imageSize: IntSize = geometry.imageSize

    override suspend fun decodeRegion(region: IntRect, sampleSize: Int): ImageBitmap {
        val size = geometry.outputSize(region, sampleSize)
        val image = BufferedImage(size.width, size.height, BufferedImage.TYPE_INT_ARGB)
        val pages = geometry.pagesIntersecting(region)

        withContext(dispatcher) {
            lock.withRender {
                val graphics = image.createGraphics()
                try {
                    // renderPageToGraphics clears the page with the background colour first, and a new
                    // Graphics2D's background is opaque black. Clear to transparent so a page without
                    // paper stays transparent, like the per-page decoder's output.
                    graphics.background = java.awt.Color(0, 0, 0, 0)
                    graphics.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
                    graphics.setRenderingHint(
                        RenderingHints.KEY_INTERPOLATION,
                        RenderingHints.VALUE_INTERPOLATION_BICUBIC,
                    )
                    beforeRender()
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
                        renderer.renderPageToGraphics(geometry.filePage(page), graphics, scale / sampleSize)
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

    /** Doesn't wait: a render in flight closes the document as it ends. */
    override fun close() = lock.close()

    companion object {
        /** Opens [path], blocking; call it off the main thread. Nothing stays open if it throws. */
        fun open(
            path: Path,
            scale: Float,
            pageRange: PdfPageRange?,
            dispatcher: CoroutineDispatcher,
            beforeRender: () -> Unit = {},
        ): PdfBoxDocumentRegionDecoder =
            over(Loader.loadPDF(path.toFile()), scale, pageRange, dispatcher, beforeRender)

        /** A decoder over [document], which it now owns: closed with the decoder, or here if this throws. */
        fun over(
            document: PDDocument,
            scale: Float,
            pageRange: PdfPageRange?,
            dispatcher: CoroutineDispatcher,
            beforeRender: () -> Unit = {},
        ): PdfBoxDocumentRegionDecoder {
            val geometry = try {
                document.pageGeometry(scale, pageRange)
            } catch (@Suppress("TooGenericExceptionCaught") failure: Throwable) {
                document.close()
                throw failure
            }
            return PdfBoxDocumentRegionDecoder(document, geometry, scale, dispatcher, beforeRender)
        }

        private fun PDDocument.pageGeometry(scale: Float, pageRange: PdfPageRange?): StripGeometry {
            val filePages = pageRange.pagesOf(numberOfPages)
            val firstPage = getPage(filePages.first)
            val box = firstPage.cropBox
            val rotated = firstPage.rotation % HALF_TURN != 0
            val widthPts = if (rotated) box.height else box.width
            val heightPts = if (rotated) box.width else box.height
            return StripGeometry(
                filePages = filePages,
                pageWidth = (widthPts * scale).roundToInt(),
                pageHeight = (heightPts * scale).roundToInt(),
            )
        }

        private const val HALF_TURN = 180
    }
}
