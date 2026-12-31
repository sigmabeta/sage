package net.sigmabeta.sage.ui.paper

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.unit.IntRect
import net.sigmabeta.sage.pdf.DocumentRegionDecoder
import kotlin.math.abs
import kotlin.math.roundToInt

internal fun ImageBitmap.pixels() = IntArray(width * height).also { readPixels(it) }

/** All of a one-Page document. */
internal suspend fun DocumentRegionDecoder.wholePage(sampleSize: Int): Shown =
    Shown(decodeRegion(IntRect(0, 0, imageSize.width, imageSize.height), sampleSize))

/** A Page as it is shown, looked at in PDF points from the top left. */
internal class Shown(private val image: ImageBitmap) {
    private val pixels = image.pixels()
    private val perPoint = image.width / ScanFixtures.PAGE_WIDTH

    /** How much ink there is over a patch: from 0, all paper, to 1, all solid ink. */
    fun inkIn(patch: IntRect, paper: PagePaper): Float {
        var ink = 0f
        var seen = 0
        forEachPixel(patch) { colour ->
            ink += colour.distanceTo(paper.paperColor)
            seen++
        }
        return ink / seen / paper.contentColor.distanceTo(paper.paperColor)
    }

    fun at(x: Float, y: Float) = Color(pixels[(y * perPoint).toInt() * image.width + (x * perPoint).toInt()])

    /** The share of pixels in a patch that are [paper], give or take [tolerance]. */
    fun shareOfPaper(patch: IntRect, paper: PagePaper, tolerance: Float): Float {
        var matching = 0
        var seen = 0
        forEachPixel(patch) { colour ->
            seen++
            if (colour.distanceTo(paper.paperColor) <= tolerance) matching++
        }
        return matching / seen.toFloat()
    }

    /**
     * How dark a staff line is, from 0 (paper) to 1 (ink), at the faintest of the columns from 330 to
     * 550 points, where there are no notes.
     */
    fun lineStrength(staff: Int, line: Int, paper: PagePaper): Float {
        val y = ScanFixtures.lineY(staff, line)
        return (330..550 step 5).minOf { x ->
            val rows = ((y - 1f) * perPoint).roundToInt()..((y + 1.5f) * perPoint).roundToInt()
            rows.maxOf { row ->
                val colour = Color(pixels[row * image.width + (x * perPoint).toInt()])
                colour.distanceTo(paper.paperColor) / paper.contentColor.distanceTo(paper.paperColor)
            }
        }
    }

    private fun forEachPixel(patch: IntRect, look: (Color) -> Unit) {
        for (y in (patch.top * perPoint).toInt() until (patch.bottom * perPoint).toInt()) {
            for (x in (patch.left * perPoint).toInt() until (patch.right * perPoint).toInt()) {
                look(Color(pixels[y * image.width + x]))
            }
        }
    }
}

/** The largest difference in any channel. */
internal fun Color.distanceTo(other: Color): Float =
    maxOf(abs(red - other.red), abs(green - other.green), abs(blue - other.blue), abs(alpha - other.alpha))
