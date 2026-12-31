@file:Suppress("MagicNumber")

package net.sigmabeta.sage.ui.paper

import net.sigmabeta.sage.pdf.hasOwnPaper
import net.sigmabeta.sage.pdf.isLightAndOpaque
import kotlin.math.roundToInt

/**
 * The paper a scan brings with it: how bright it is in each part of the Page, and how dark the ink is.
 *
 * Dividing a pixel by the paper around it leaves white paper and dark ink, whatever the shading. The
 * brightness is kept as a coarse grid over the whole Page and read between its cells, so neighbouring
 * tiles agree where they meet.
 *
 * @param gains per cell, red then green then blue: what turns its paper white, in 1/65536ths.
 * @param black the level, of 255, of the darkest ink once its paper is white.
 */
internal class ScannedPaper private constructor(
    private val columns: Int,
    private val rows: Int,
    private val gains: IntArray,
    private val black: Int,
) {
    /**
     * Recolours a tile's straight [argb] pixels in place, leaving them opaque.
     *
     * @param tile where the tile lies on the Page, as fractions of the Page's size.
     */
    fun recolour(argb: IntArray, width: Int, tile: PageArea, paper: PagePaper) {
        val height = argb.size / width
        val across = GridAxis(width, tile.left, tile.right, columns)
        val down = GridAxis(height, tile.top, tile.bottom, rows)
        val tones = Tones(paper, black)
        val rowGains = IntArray(gains.size / rows)
        for (y in 0 until height) {
            blendRows(down.cell[y], down.toNext[y], rowGains)
            recolourRow(argb, y * width, across, rowGains, tones)
        }
    }

    /** The gains along one line of pixels, [toNext]/256 of the way from grid row [row] to the next. */
    private fun blendRows(row: Int, toNext: Int, into: IntArray) {
        val from = row * into.size
        val next = minOf(row + 1, rows - 1) * into.size
        for (i in into.indices) into[i] = between(gains[from + i], gains[next + i], toNext)
    }

    private fun recolourRow(argb: IntArray, start: Int, across: GridAxis, rowGains: IntArray, tones: Tones) {
        for (x in across.cell.indices) {
            val pixel = argb[start + x]
            val cell = across.cell[x] * 3
            val next = minOf(cell + 3, rowGains.size - 3)
            val toNext = across.toNext[x]
            argb[start + x] = tones.lay(
                alpha = pixel ushr 24,
                red = (pixel shr 16 and 0xFF) * between(rowGains[cell], rowGains[next], toNext) shr 16,
                green = (pixel shr 8 and 0xFF) * between(rowGains[cell + 1], rowGains[next + 1], toNext) shr 16,
                blue = (pixel and 0xFF) * between(rowGains[cell + 2], rowGains[next + 2], toNext) shr 16,
            )
        }
    }

    companion object {
        /**
         * Reads the paper off a whole Page's straight [argb] pixels. Null when the Page needs none of
         * this: it brings no paper (see [hasOwnPaper]), or its paper is already plain white.
         */
        fun of(argb: IntArray, width: Int): ScannedPaper? {
            if (!hasOwnPaper(argb)) return null
            val levels = PaperLevels.of(argb, width)
            return if (levels.isWhite) null else ScannedPaper(levels.columns, levels.rows, levels.gains(), levels.black)
        }
    }
}

/** A part of a Page, in fractions of its width and height. */
internal class PageArea(val left: Float, val top: Float, val right: Float, val bottom: Float) {
    companion object {
        val Whole = PageArea(0f, 0f, 1f, 1f)
    }
}

/** For each of [pixels] along one side of a tile, the grid cell before it and how far on it is, in 1/256ths. */
private class GridAxis(pixels: Int, start: Float, end: Float, cells: Int) {
    val cell = IntArray(pixels)
    val toNext = IntArray(pixels)

    init {
        for (i in 0 until pixels) {
            val onPage = start + (i + 0.5f) / pixels * (end - start)
            val onGrid = (onPage * cells - 0.5f).coerceIn(0f, cells - 1f)
            cell[i] = onGrid.toInt()
            toNext[i] = ((onGrid - cell[i]) * 256f).toInt()
        }
    }
}

/** Puts levels between ink (0) and white paper (255) in a [PagePaper]'s colours. */
private class Tones(paper: PagePaper, black: Int) {
    private val sheet = paper.paperColor.let { intArrayOf(it.red.toLevel(), it.green.toLevel(), it.blue.toLevel()) }
    private val red = ramp(paper.contentColor.red, paper.paperColor.red, black)
    private val green = ramp(paper.contentColor.green, paper.paperColor.green, black)
    private val blue = ramp(paper.contentColor.blue, paper.paperColor.blue, black)

    /** The colour of a pixel of these levels, over the paper where it isn't opaque. */
    fun lay(alpha: Int, red: Int, green: Int, blue: Int): Int {
        val r = over(this.red[minOf(red, 255)], sheet[0], alpha)
        val g = over(this.green[minOf(green, 255)], sheet[1], alpha)
        val b = over(this.blue[minOf(blue, 255)], sheet[2], alpha)
        return OPAQUE or (r shl 16) or (g shl 8) or b
    }

    private fun over(ink: Int, sheet: Int, alpha: Int) =
        if (alpha == 255) ink else (ink * alpha + sheet * (255 - alpha) + 127) / 255

    private fun Float.toLevel() = (this * 255f).roundToInt()

    private fun ramp(ink: Float, sheet: Float, black: Int) = IntArray(256) { level ->
        val toPaper = ((level - black) / (NOISE_FLOOR - black)).coerceIn(0f, 1f)
        (ink + toPaper * (sheet - ink)).toLevel()
    }

    private companion object {
        const val OPAQUE = 0xFF shl 24

        /** Anything this close to its paper's level, of 255, is noise and becomes paper. */
        const val NOISE_FLOOR = 0.95f * 255f
    }
}

/** The brightness of a scan's paper in each cell of a grid over the Page. */
private class PaperLevels(val columns: Int, val rows: Int, private val levels: IntArray, val black: Int) {
    val isWhite = levels.all { it >= 254 }

    fun gains() = IntArray(levels.size) { (255 shl 16) / levels[it] }

    companion object {
        /** Fine enough to follow the shadow along a binding, and coarse enough that a cell holds some paper. */
        private const val ROWS = 36

        /** Paper is the level this far up a cell's light pixels, past its thin lines and half-inked edges. */
        private const val PAPER_PERCENTILE = 0.8f

        fun of(argb: IntArray, width: Int): PaperLevels {
            val grid = CellGrid(argb, width, ROWS)
            val levels = IntArray(grid.columns * grid.rows * 3)
            for (cell in 0 until grid.columns * grid.rows) grid.paperOf(cell, PAPER_PERCENTILE, levels)
            fillGaps(levels, grid.columns)
            val even = withoutOddCells(levels, grid.columns)
            return PaperLevels(grid.columns, grid.rows, even, blackLevel(argb, even))
        }

        /** The ink's level: the darkest half percent of the Page, but never lighter than a quarter. */
        private fun blackLevel(argb: IntArray, levels: IntArray): Int {
            val paper = levels.filterIndexed { i, _ -> i % 3 == 1 }.average().toFloat()
            val counts = IntArray(256)
            var opaque = 0
            for (pixel in argb) {
                if (pixel ushr 24 != 0xFF) continue
                counts[pixel shr 8 and 0xFF]++
                opaque++
            }
            return (counts.levelAt(opaque / 200) * 255f / paper).toInt().coerceIn(0, 64)
        }
    }
}

/** A Page's pixels cut into about square cells, [rows] of them down the Page. */
private class CellGrid(private val argb: IntArray, private val width: Int, wantedRows: Int) {
    private val height = argb.size / width
    val rows = minOf(wantedRows, height)
    val columns = (rows * width / height).coerceIn(1, width)

    /**
     * Writes a cell's paper level into [levels], a channel at a time; leaves 0s when fewer than a
     * quarter of its pixels could be paper, as in a photograph or a scanner's black edge.
     */
    fun paperOf(cell: Int, percentile: Float, levels: IntArray) {
        val counts = Array(3) { IntArray(256) }
        val light = count(cell % columns, cell / columns, counts)
        val area = (width / columns) * (height / rows)
        if (light < maxOf(1, area / 4)) return
        val rank = ((light - 1) * percentile).toInt()
        for (channel in 0 until 3) levels[cell * 3 + channel] = maxOf(1, counts[channel].levelAt(rank))
    }

    private fun count(column: Int, row: Int, counts: Array<IntArray>): Int {
        var light = 0
        for (y in row * height / rows until (row + 1) * height / rows) {
            for (x in column * width / columns until (column + 1) * width / columns) {
                val pixel = argb[y * width + x]
                if (!isLightAndOpaque(pixel)) continue
                light++
                for (channel in 0 until 3) counts[channel][pixel shr (16 - 8 * channel) and 0xFF]++
            }
        }
        return light
    }
}

/** The level the [rank]th darkest of the counted pixels has. */
private fun IntArray.levelAt(rank: Int): Int {
    var seen = 0
    for (level in indices) {
        seen += this[level]
        if (seen > rank) return level
    }
    return lastIndex
}

/** Gives cells without a level (0) their neighbours', working inwards until every cell has one. */
private fun fillGaps(levels: IntArray, columns: Int) {
    while (levels.any { it == 0 }) {
        val before = levels.copyOf()
        for (i in levels.indices) {
            if (before[i] == 0) levels[i] = neighbours(before, columns, i).filter { it > 0 }.averageLevel()
        }
    }
}

/** Holds each cell within the range of those around it, so one odd cell leaves no mark and a slope stays. */
private fun withoutOddCells(levels: IntArray, columns: Int) = IntArray(levels.size) { i ->
    val around = neighbours(levels, columns, i)
    if (around.isEmpty()) levels[i] else levels[i].coerceIn(around.min(), around.max())
}

private fun List<Int>.averageLevel() = if (isEmpty()) 0 else average().roundToInt()

/** The same channel of the up to eight cells around index [i]. */
private fun neighbours(levels: IntArray, columns: Int, i: Int): List<Int> {
    val rows = levels.size / 3 / columns
    val column = i / 3 % columns
    val row = i / 3 / columns
    return (maxOf(row - 1, 0)..minOf(row + 1, rows - 1)).flatMap { y ->
        (maxOf(column - 1, 0)..minOf(column + 1, columns - 1)).map { x -> (y * columns + x) * 3 + i % 3 }
    }.filter { it != i }.map { levels[it] }
}

private fun between(from: Int, to: Int, step: Int) = from + ((to - from) * step shr 8)
