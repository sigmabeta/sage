package net.sigmabeta.sage.ui.pagestrip

import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import net.sigmabeta.sage.pdf.DocumentRegionDecoder

/**
 * A document of [pageCount] Pages of [pageWidth] x [pageHeight] virtual pixels that decodes every
 * region flat, each Page in its [pageColour] (grey unless given), and records what it was asked for.
 */
class FlatColourDecoder(
    override val pageCount: Int = 5,
    private val pageWidth: Int = 2000,
    private val pageHeight: Int = 2600,
    private val pageColour: (page: Int) -> Color = { Color.Gray },
) : DocumentRegionDecoder {
    data class Request(val region: IntRect, val sampleSize: Int)

    private val recorded = mutableListOf<Request>()

    /** Every `decodeRegion` call so far, in order. */
    val requests: List<Request> get() = synchronized(recorded) { recorded.toList() }

    override val pageAspectRatio: Float = pageWidth / pageHeight.toFloat()

    override val imageSize = IntSize(pageCount * pageWidth, pageHeight)

    override suspend fun decodeRegion(region: IntRect, sampleSize: Int): ImageBitmap {
        synchronized(recorded) { recorded += Request(region, sampleSize) }
        val bitmap = ImageBitmap(maxOf(1, region.width / sampleSize), maxOf(1, region.height / sampleSize))
        val canvas = Canvas(bitmap)
        for (page in region.left / pageWidth..(region.right - 1) / pageWidth) {
            val left = (page * pageWidth - region.left) / sampleSize.toFloat()
            canvas.drawRect(
                Rect(left, 0f, left + pageWidth / sampleSize.toFloat(), bitmap.height.toFloat()),
                Paint().apply { color = pageColour(page) },
            )
        }
        return bitmap
    }

    override fun close() = Unit
}
