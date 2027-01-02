package net.sigmabeta.sage.ui.pagestrip

import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import kotlinx.coroutines.CompletableDeferred
import net.sigmabeta.sage.pdf.DocumentRegionDecoder
import net.sigmabeta.sage.pdf.PageMargins

/**
 * A document of white Pages of [WIDTH] x [HEIGHT] virtual pixels, each with a block of [ink] that [INK] is around.
 * It tells the looks for margins, which render a whole Page at a sample size of 2, from the tiles. Looks wait for
 * [looksGate] from Page [firstGatedLook] on.
 */
internal class MarginedDecoder(
    override val pageCount: Int = 5,
    private val ink: Color = Color.Black,
    private val firstGatedLook: Int = 0,
) : DocumentRegionDecoder {
    private val looked = mutableListOf<Int>()
    private val decoded = mutableListOf<Pair<IntRect, Int>>()

    /** The Pages looked at for their margins, in order. */
    val looks: List<Int> get() = synchronized(looked) { looked.toList() }

    /** The tiles decoded, in order. */
    val tiles: List<Pair<IntRect, Int>> get() = synchronized(decoded) { decoded.toList() }

    /** See [firstGatedLook]. */
    val looksGate = CompletableDeferred<Unit>()

    /** Tiles wait for this. */
    val tilesGate = CompletableDeferred<Unit>()

    override val pageAspectRatio = WIDTH / HEIGHT.toFloat()
    override val imageSize = IntSize(pageCount * WIDTH, HEIGHT)

    override suspend fun decodeRegion(region: IntRect, sampleSize: Int): ImageBitmap {
        if (sampleSize == LOOK_SAMPLE_SIZE && region.width == WIDTH && region.height == HEIGHT) {
            synchronized(looked) { looked += region.left / WIDTH }
            if (region.left / WIDTH >= firstGatedLook) looksGate.await()
        } else {
            synchronized(decoded) { decoded += region to sampleSize }
            tilesGate.await()
        }
        return draw(region, sampleSize)
    }

    private fun draw(region: IntRect, sampleSize: Int): ImageBitmap {
        val bitmap = ImageBitmap(maxOf(1, region.width / sampleSize), maxOf(1, region.height / sampleSize))
        val canvas = Canvas(bitmap)
        fun fill(area: IntRect, colour: Color) {
            val at = area.translate(-region.left, -region.top)
            val scale = sampleSize.toFloat()
            canvas.drawRect(
                Rect(at.left / scale, at.top / scale, at.right / scale, at.bottom / scale),
                Paint().apply {
                    color = colour
                    isAntiAlias = false
                },
            )
        }
        for (page in region.left / WIDTH..(region.right - 1) / WIDTH) {
            fill(IntRect(page * WIDTH, 0, (page + 1) * WIDTH, HEIGHT), Color.White)
            fill(INK.translate(page * WIDTH, 0), ink)
        }
        return bitmap
    }

    override fun close() = Unit

    companion object {
        const val WIDTH = 2000
        const val HEIGHT = 2600
        private const val LOOK_SAMPLE_SIZE = 2

        /** On whole pixels at any sample size. */
        val INK = IntRect(left = 320, top = 640, right = 1760, bottom = 2400)

        /** What leaves only the ink, to the pixel. */
        val EXACT = PageMargins(
            left = INK.left / WIDTH.toFloat(),
            top = INK.top / HEIGHT.toFloat(),
            right = 1f - INK.right / WIDTH.toFloat(),
            bottom = 1f - INK.bottom / HEIGHT.toFloat(),
        )
    }
}
