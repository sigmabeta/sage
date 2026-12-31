package net.sigmabeta.sage.ui.paper

import androidx.compose.ui.graphics.toArgb
import net.sigmabeta.sage.pdf.hasOwnPaper
import net.sigmabeta.sage.pdf.isLightAndOpaque
import kotlin.math.abs
import kotlin.math.roundToInt

/** Red, green and blue, in the order the grids below hold them. */
private const val CHANNELS = 3
private const val GREEN = 1
private const val BLUE = 2

private const val ALPHA_SHIFT = 24
private const val RED_SHIFT = 16
private const val GREEN_SHIFT = 8

/** The brightest level of a channel, and the alpha of an opaque pixel. */
private const val MAX_LEVEL = 255
private const val LEVELS = 256

/** Gains are in 1/65536ths, and steps between two grid cells in 1/256ths. */
private const val GAIN_BITS = 16
private const val STEP_BITS = 8
private const val STEPS = 1 shl STEP_BITS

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
            val cell = across.cell[x] * CHANNELS
            val next = minOf(cell + CHANNELS, rowGains.size - CHANNELS)
            val toNext = across.toNext[x]
            argb[start + x] = tones.lay(
                alpha = pixel ushr ALPHA_SHIFT,
                red = pixel.red * between(rowGains[cell], rowGains[next], toNext) shr GAIN_BITS,
                green = pixel.green * between(rowGains[cell + GREEN], rowGains[next + GREEN], toNext) shr GAIN_BITS,
                blue = pixel.blue * between(rowGains[cell + BLUE], rowGains[next + BLUE], toNext) shr GAIN_BITS,
            )
        }
    }

    companion object {
        /**
         * Reads the paper off a whole Page's straight [argb] pixels. Null when the Page needs none of
         * this: it brings no paper (see [hasOwnPaper]), or its paper is already plain white.
         */
        fun of(argb: IntArray, width: Int): ScannedPaper? {
            if (!hasOwnPaper(argb) || isDrawnOnWhite(argb, width)) return null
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

/** From the edge of a pixel or a cell to its middle. */
private const val HALF = 0.5f

/** For each of [pixels] along one side of a tile, the grid cell before it and how far on it is, in 1/256ths. */
private class GridAxis(pixels: Int, start: Float, end: Float, cells: Int) {
    val cell = IntArray(pixels)
    val toNext = IntArray(pixels)

    init {
        for (i in 0 until pixels) {
            val onPage = start + (i + HALF) / pixels * (end - start)
            val onGrid = (onPage * cells - HALF).coerceIn(0f, cells - 1f)
            cell[i] = onGrid.toInt()
            toNext[i] = ((onGrid - cell[i]) * STEPS).toInt()
        }
    }
}

/** Puts levels between ink (0) and white paper (255) in a [PagePaper]'s colours. */
private class Tones(paper: PagePaper, black: Int) {
    private val sheet = paper.paperColor.toArgb()
    private val red = ramp(paper.contentColor.red, paper.paperColor.red, black)
    private val green = ramp(paper.contentColor.green, paper.paperColor.green, black)
    private val blue = ramp(paper.contentColor.blue, paper.paperColor.blue, black)

    /** The colour of a pixel of these levels, over the paper where it isn't opaque. */
    fun lay(alpha: Int, red: Int, green: Int, blue: Int): Int {
        val r = over(this.red[minOf(red, MAX_LEVEL)], sheet.red, alpha)
        val g = over(this.green[minOf(green, MAX_LEVEL)], sheet.green, alpha)
        val b = over(this.blue[minOf(blue, MAX_LEVEL)], sheet.blue, alpha)
        return OPAQUE or (r shl RED_SHIFT) or (g shl GREEN_SHIFT) or b
    }

    private fun over(ink: Int, sheet: Int, alpha: Int) =
        if (alpha == MAX_LEVEL) ink else (ink * alpha + sheet * (MAX_LEVEL - alpha) + MAX_LEVEL / 2) / MAX_LEVEL

    private fun Float.toLevel() = (this * MAX_LEVEL).roundToInt()

    private fun ramp(ink: Float, sheet: Float, black: Int) = IntArray(LEVELS) { level ->
        val toPaper = ((level - black) / (NOISE_FLOOR - black)).coerceIn(0f, 1f)
        (ink + toPaper * (sheet - ink)).toLevel()
    }

    private companion object {
        const val OPAQUE = MAX_LEVEL shl ALPHA_SHIFT

        /** Anything this close to its paper's level, of 255, is noise and becomes paper. */
        const val NOISE_FLOOR = 0.95f * MAX_LEVEL
    }
}

/** The brightness of a scan's paper in each cell of a grid over the Page. */
private class PaperLevels(val columns: Int, val rows: Int, private val levels: IntArray, val black: Int) {
    val isWhite = levels.all { it >= PLAIN_WHITE }

    fun gains() = IntArray(levels.size) { (MAX_LEVEL shl GAIN_BITS) / levels[it] }

    companion object {
        /** Fine enough to follow the shadow along a binding, and coarse enough that a cell holds some paper. */
        private const val ROWS = 36

        /**
         * The least height of a cell, in pixels. In a smaller one, as a thumbnail would have, a blurred line can
         * be all there is, and would pass for paper. Every render of 252 pixels or more keeps all its rows.
         */
        private const val LEAST_CELL = 7

        /** Paper is the level this far up a cell's light pixels, past its thin lines and half-inked edges. */
        private const val PAPER_PERCENTILE = 0.8f

        /** The darkest one in this many pixels are taken for solid ink. */
        private const val INK_SHARE = 200

        /** Ink is never taken to be lighter than this, so a Page with only faint marks isn't blown up. */
        private const val LIGHTEST_INK = 64

        fun of(argb: IntArray, width: Int): PaperLevels {
            val grid = CellGrid(argb, width, ROWS.coerceAtMost(argb.size / width / LEAST_CELL).coerceAtLeast(1))
            val levels = IntArray(grid.columns * grid.rows * CHANNELS)
            for (cell in 0 until grid.columns * grid.rows) grid.paperOf(cell, PAPER_PERCENTILE, levels)
            fillGaps(levels, grid.columns)
            val even = withoutOddCells(levels, grid.columns)
            return PaperLevels(grid.columns, grid.rows, even, blackLevel(argb, even))
        }

        /** The ink's level, once its paper is white. */
        private fun blackLevel(argb: IntArray, levels: IntArray): Int {
            val paper = levels.filterIndexed { i, _ -> i % CHANNELS == GREEN }.average().toFloat()
            val counts = IntArray(LEVELS)
            var opaque = 0
            for (pixel in argb) {
                if (pixel ushr ALPHA_SHIFT != MAX_LEVEL) continue
                counts[pixel.green]++
                opaque++
            }
            return (counts.levelAt(opaque / INK_SHARE) * MAX_LEVEL / paper).toInt().coerceIn(0, LIGHTEST_INK)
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
        val counts = Array(CHANNELS) { IntArray(LEVELS) }
        val light = count(cell % columns, cell / columns, counts)
        val area = (width / columns) * (height / rows)
        if (light < maxOf(1, area / LEAST_PAPER_SHARE)) return
        val rank = ((light - 1) * percentile).toInt()
        for (channel in 0 until CHANNELS) {
            levels[cell * CHANNELS + channel] = maxOf(DARKEST_PAPER, counts[channel].levelAt(rank))
        }
    }

    private fun count(column: Int, row: Int, counts: Array<IntArray>): Int {
        var light = 0
        for (y in row * height / rows until (row + 1) * height / rows) {
            for (x in column * width / columns until (column + 1) * width / columns) {
                val pixel = argb[y * width + x]
                if (!isLightAndOpaque(pixel)) continue
                light++
                counts[0][pixel.red]++
                counts[GREEN][pixel.green]++
                counts[BLUE][pixel.blue]++
            }
        }
        return light
    }

    private companion object {
        /** A cell shows its paper when at least one in this many of its pixels is light. */
        const val LEAST_PAPER_SHARE = 4

        /** The least a channel of coloured paper is taken to have, which bounds what it is multiplied by. */
        const val DARKEST_PAPER = 32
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
    val rows = levels.size / CHANNELS / columns
    val column = i / CHANNELS % columns
    val row = i / CHANNELS / columns
    return (maxOf(row - 1, 0)..minOf(row + 1, rows - 1)).flatMap { y ->
        (maxOf(column - 1, 0)..minOf(column + 1, columns - 1)).map { x -> (y * columns + x) * CHANNELS + i % CHANNELS }
    }.filter { it != i }.map { levels[it] }
}

/**
 * True for a Page drawn on a white background of its own, whatever pale panels it has: white is there, and
 * hardly any of its light pixels are shaded. The shadows of a scan are slopes and noise, a small step from one
 * pixel to the next. A panel is flat and ends in one large step, and so do the soft edges of small print.
 */
private fun isDrawnOnWhite(argb: IntArray, width: Int): Boolean {
    var light = 0
    var white = 0
    var shaded = 0
    for (i in argb.indices) {
        if (!isLightAndOpaque(argb[i])) continue
        light++
        when {
            argb[i].green >= PLAIN_WHITE -> white++
            isShaded(argb, i, width) -> shaded++
        }
    }
    return white >= light / LEAST_WHITE_SHARE && shaded < light / LEAST_SHADED_SHARE
}

/** True when both the next pixel and the one below are within a small step of this one, and not both the same. */
private fun isShaded(argb: IntArray, i: Int, width: Int): Boolean {
    val next = if ((i + 1) % width == 0) 0 else abs(argb[i].green - argb[i + 1].green)
    val below = if (i + width >= argb.size) 0 else abs(argb[i].green - argb[i + width].green)
    return maxOf(next, below) in 1..SMALL_STEP
}

/** Paper at least this bright needs nothing done to it. */
private const val PLAIN_WHITE = 254

/** A Page is drawn on white when at least one in this many of its light pixels is white... */
private const val LEAST_WHITE_SHARE = 10

/**
 * ...and fewer than one in this many is shaded. Drawn Pages have about one in 100 as thumbnails, from soft edges,
 * and far fewer at full size; scans with shadows have one in 45 as thumbnails, and one in 11 at full size.
 */
private const val LEAST_SHADED_SHARE = 64

/** The most two neighbouring pixels of a shadow differ, in levels. */
private const val SMALL_STEP = 3

private fun between(from: Int, to: Int, step: Int) = from + ((to - from) * step shr STEP_BITS)

private val Int.red get() = this shr RED_SHIFT and MAX_LEVEL
private val Int.green get() = this shr GREEN_SHIFT and MAX_LEVEL
private val Int.blue get() = this and MAX_LEVEL
