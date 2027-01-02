package net.sigmabeta.sage.pdf

import kotlin.math.roundToInt

/**
 * How dark each pixel of a rendered Page is beside the paper around it: 255 is paper, or nothing, and 0 is
 * black. So ink is told from paper the same way on a typeset Page, which is ink on nothing, and on a scan,
 * whose grey or yellow paper is unevenly lit.
 */
internal class PageInk private constructor(val width: Int, val height: Int, private val levels: IntArray) {
    /** One point of a Page of music the size of US Letter, in pixels: what sizes on the Page are given in. */
    val unit: Float = maxOf(width, height) / LETTER_HEIGHT

    fun level(x: Int, y: Int): Int = levels[y * width + x]

    fun isInk(x: Int, y: Int): Boolean = level(x, y) < INK_BELOW

    fun clear(x: Int, y: Int) {
        levels[y * width + x] = PAPER
    }

    /** [units] in pixels, at least 1. */
    fun pixels(units: Float): Int = (units * unit).roundToInt().coerceAtLeast(1)

    companion object {
        /** The long side of US Letter, in points. */
        private const val LETTER_HEIGHT = 792f

        private const val PAPER = 255

        /**
         * A pixel is ink when it is this much darker than its paper. A hairline that covers an eighth of a pixel
         * is, and the noise of a scan isn't.
         */
        private const val INK_BELOW = 224

        private const val ALPHA_SHIFT = 24

        /** @param argb the Page's straight ARGB pixels. */
        fun of(argb: IntArray, width: Int): PageInk {
            val height = argb.size / width
            val paper = if (hasOwnPaper(argb)) PaperGrid.of(argb, width) else null
            val levels = IntArray(argb.size) { i ->
                val alpha = argb[i] ushr ALPHA_SHIFT
                val around = paper?.levelAt(i % width, i / width) ?: PAPER
                val level = minOf(PAPER, brightness(argb[i]) * PAPER / around)
                (level * alpha + PAPER * (PAPER - alpha)) / PAPER
            }
            return PageInk(width, height, levels)
        }
    }
}

/** The brightness of a scan's paper, in square cells over the Page. */
private class PaperGrid(private val cell: Int, private val columns: Int, private val levels: IntArray) {
    fun levelAt(x: Int, y: Int): Int = levels[y / cell * columns + x / cell]

    companion object {
        /** Cells this many to a Page's long side hold some paper between two staves. */
        private const val CELLS = 36

        private const val LEVELS = 256

        /** Paper is the level this far up the light pixels, past thin lines and half-inked edges. */
        private const val PAPER_PERCENTILE = 0.8f

        /** With fewer light pixels than one in this many, a cell shows no paper of its own. */
        private const val LEAST_PAPER_SHARE = 4

        /** Paper in a shadow is never taken to be darker than this much of the Page's, so that grey areas are ink. */
        private const val DARKEST_PAPER = 0.7f

        fun of(argb: IntArray, width: Int): PaperGrid {
            val height = argb.size / width
            val cell = (maxOf(width, height) / CELLS).coerceAtLeast(1)
            val columns = (width + cell - 1) / cell
            val rows = (height + cell - 1) / cell
            val counts = Array(columns * rows) { IntArray(LEVELS) }
            val all = IntArray(LEVELS)
            for (i in argb.indices) {
                if (!isLightAndOpaque(argb[i])) continue
                val level = brightness(argb[i])
                counts[i / width / cell * columns + i % width / cell][level]++
                all[level]++
            }
            val usual = all.paperLevel()
            val darkest = (usual * DARKEST_PAPER).toInt()
            val levels = IntArray(counts.size) { i ->
                if (counts[i].sum() < cell * cell / LEAST_PAPER_SHARE) 0 else maxOf(darkest, counts[i].paperLevel())
            }
            // Every cell may be too inked to show its paper, as on a tiny image.
            if (levels.all { it == 0 }) levels.fill(usual) else fillGaps(levels, columns)
            return PaperGrid(cell, columns, levels)
        }

        /** Gives cells without a level (0), as under a scan's dark edge, that of the cells around them. */
        private fun fillGaps(levels: IntArray, columns: Int) {
            while (levels.any { it == 0 }) {
                val before = levels.copyOf()
                for (i in levels.indices) {
                    if (before[i] == 0) levels[i] = before.meanAround(i, columns)
                }
            }
        }

        /** The mean of the levels there are around cell [i], or 0 without any. */
        private fun IntArray.meanAround(i: Int, columns: Int): Int {
            var sum = 0
            var count = 0
            for (row in maxOf(i / columns - 1, 0)..minOf(i / columns + 1, size / columns - 1)) {
                for (column in maxOf(i % columns - 1, 0)..minOf(i % columns + 1, columns - 1)) {
                    val level = this[row * columns + column]
                    if (level == 0) continue
                    sum += level
                    count++
                }
            }
            return if (count == 0) 0 else sum / count
        }

        private fun IntArray.paperLevel(): Int {
            val rank = (sum() * PAPER_PERCENTILE).toInt()
            var seen = 0
            return indices.firstOrNull { level ->
                seen += this[level]
                seen > rank
            } ?: lastIndex
        }
    }
}

/** How bright a pixel's colour looks, of 255. Green counts twice, being about half of what the eye sees. */
private fun brightness(argb: Int): Int {
    val red = argb shr RED_SHIFT and CHANNEL
    val green = argb shr GREEN_SHIFT and CHANNEL
    return (red + green + green + (argb and CHANNEL)) / BRIGHTNESS_PARTS
}

private const val RED_SHIFT = 16
private const val GREEN_SHIFT = 8
private const val CHANNEL = 0xFF
private const val BRIGHTNESS_PARTS = 4
