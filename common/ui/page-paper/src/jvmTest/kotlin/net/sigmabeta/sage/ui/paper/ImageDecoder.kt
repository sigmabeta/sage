package net.sigmabeta.sage.ui.paper

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import net.sigmabeta.sage.pdf.DocumentRegionDecoder
import java.awt.image.BufferedImage

/**
 * A document whose Pages are [pages], equally sized images. It cuts tiles out exactly, keeping every
 * nth pixel, and records what it was asked for.
 */
internal class ImageDecoder(private vararg val pages: BufferedImage) : DocumentRegionDecoder {
    private val recorded = mutableListOf<Pair<IntRect, Int>>()

    /** Every `decodeRegion` call so far, in order. */
    val requests: List<Pair<IntRect, Int>> get() = synchronized(recorded) { recorded.toList() }

    var closed = false
        private set

    override val pageCount = pages.size
    override val imageSize = IntSize(pages.sumOf { it.width }, pages.maxOfOrNull { it.height } ?: 0)
    override val pageAspectRatio = 0.75f

    override suspend fun decodeRegion(region: IntRect, sampleSize: Int): ImageBitmap {
        synchronized(recorded) { recorded += region to sampleSize }
        val tile = BufferedImage(
            maxOf(1, region.width / sampleSize),
            maxOf(1, region.height / sampleSize),
            BufferedImage.TYPE_INT_ARGB,
        )
        for (y in 0 until tile.height) {
            for (x in 0 until tile.width) {
                tile.setRGB(x, y, pixel(region.left + x * sampleSize, region.top + y * sampleSize))
            }
        }
        return tile.toComposeImageBitmap()
    }

    private fun pixel(x: Int, y: Int): Int {
        val inside = x in 0 until imageSize.width && y in 0 until imageSize.height
        return if (inside) pages[x / pages[0].width].getRGB(x % pages[0].width, y) else 0
    }

    override fun close() {
        closed = true
    }
}
