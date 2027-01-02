package net.sigmabeta.sage.pdf

/**
 * Finds lines too faint and thin for any one pixel of them to be told from noise, such as a pencilled hairpin in a
 * pale scan. The mean of a few pixels can: it keeps most of a line, and evens out noise. It is compared with the
 * paper a little further around, so wide, soft shadows don't count.
 */
internal class FaintLines(private val ink: PageInk) {
    private val levels = Sums(ink.width, ink.height) { x, y -> ink.level(x, y) }
    private val inked = Sums(ink.width, ink.height) { x, y -> if (ink.isInk(x, y)) 1 else 0 }
    private val around = ink.pixels(AROUND)
    private val least = leastDifference()

    /** True when there may be a faint line at a pixel, and no ink. Only a long row of them is one. */
    fun isFaint(x: Int, y: Int): Boolean = darkness(x, y) >= least && inked.sum(x, y, 1) == 0

    /** How much darker it is right here than around, in levels. */
    private fun darkness(x: Int, y: Int): Float = levels.mean(x, y, around) - levels.mean(x, y, 1)

    /** What is out of reach of the noise on this Page's bare paper. */
    private fun leastDifference(): Float {
        val counts = IntArray(BINS)
        for (y in 0 until ink.height step SAMPLE) {
            for (x in 0 until ink.width step SAMPLE) {
                if (inked.sum(x, y, around) > 0) continue
                counts[(BINS / 2 + darkness(x, y) * BINS_PER_LEVEL).toInt().coerceIn(0, BINS - 1)]++
            }
        }
        val spread = (counts.binAt(ONE_DEVIATION) - counts.binAt(MIDDLE)) / BINS_PER_LEVEL
        return maxOf(LEAST_DIFFERENCE, spread * DEVIATIONS)
    }

    private fun IntArray.binAt(part: Float): Int {
        val rank = (sum() * part).toInt()
        var seen = 0
        return indices.firstOrNull { bin ->
            seen += this[bin]
            seen > rank
        } ?: 0
    }

    private companion object {
        /** In units: how far around a place its paper is looked at. */
        const val AROUND = 6f

        /** In levels. A line that covers a tenth of two pixels in a row makes 13. */
        const val LEAST_DIFFERENCE = 10f

        /** How many times the usual noise a line must be. */
        const val DEVIATIONS = 5f
        const val MIDDLE = 0.5f
        const val ONE_DEVIATION = 0.84f

        /** One pixel in this many each way is enough to know the noise by. */
        const val SAMPLE = 3
        const val BINS = 1024
        const val BINS_PER_LEVEL = 8f
    }
}

/** Sums of a value over any square of the Page, each in the same short time. */
private class Sums(private val width: Int, private val height: Int, valueAt: (x: Int, y: Int) -> Int) {
    /** At (x, y), the sum of all above and to the left. */
    private val sums = IntArray((width + 1) * (height + 1))

    init {
        for (y in 0 until height) {
            var row = 0
            for (x in 0 until width) {
                row += valueAt(x, y)
                sums[(y + 1) * (width + 1) + x + 1] = sums[y * (width + 1) + x + 1] + row
            }
        }
    }

    /** Of the square [reach] pixels each way from the middle one, as far as it is on the Page. */
    fun sum(x: Int, y: Int, reach: Int): Int = over(x, y, reach) { left, top, right, bottom ->
        at(right, bottom) - at(left, bottom) - at(right, top) + at(left, top)
    }

    fun mean(x: Int, y: Int, reach: Int): Float =
        sum(x, y, reach) / over(x, y, reach) { left, top, right, bottom -> (right - left) * (bottom - top) }.toFloat()

    private fun at(x: Int, y: Int) = sums[y * (width + 1) + x]

    private inline fun over(x: Int, y: Int, reach: Int, of: (left: Int, top: Int, right: Int, bottom: Int) -> Int) =
        of(maxOf(x - reach, 0), maxOf(y - reach, 0), minOf(x + reach + 1, width), minOf(y + reach + 1, height))
}
