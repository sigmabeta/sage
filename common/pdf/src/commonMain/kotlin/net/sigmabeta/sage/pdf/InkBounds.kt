package net.sigmabeta.sage.pdf

import androidx.compose.ui.unit.IntRect
import kotlin.math.abs

/** Around everything on the Page that could be music, in pixels, or null when there is nothing. */
internal fun PageInk.bounds(): IntRect? {
    val marks = marks(::isInk)
    val holes = punchHoles(marks)
    val (specks, inked) = marks.filter { it !in holes }.partition { isSpeck(it.box) }
    val faint = marks(FaintLines(this)::isFaint).filter { maxOf(it.box.width, it.box.height) >= pixels(LINE) }
    val others = inked + faint
    val box = others.map { it.box }.reduceOrNull(IntRect::around) ?: return null
    // A dot belongs to what it is beside, such as a note or a word.
    val dots = specks.map { it.box }.filter { speck ->
        !box.holds(speck) && others.any { it.box.gapTo(speck) <= pixels(BESIDE) }
    }
    return dots.fold(box, IntRect::around)
}

private const val BESIDE = 24f

/** In units: the least length of a faint line. Noise that hangs together by chance is shorter. */
private const val LINE = 20f

/** Less than this each way, in units, is a speck: smaller than the smallest digit of a page number. */
private const val SPECK = 3f

private fun PageInk.isSpeck(box: IntRect) = maxOf(box.width, box.height) <= pixels(SPECK)

/** Ink that hangs together, or nearly. */
private class Mark(val box: IntRect, val inked: Int)

/**
 * Every mark on the Page, of the pixels that [isMarked]. What is less than about [NEARLY] units apart is one mark, as
 * the bits of a faint digit.
 */
private fun PageInk.marks(isMarked: (x: Int, y: Int) -> Boolean): List<Mark> {
    val cells = InkCells(this, cell = pixels(NEARLY), isMarked)
    return cells.indices.mapNotNull { cells.takeMarkAt(it) }
}

private const val NEARLY = 3f

/** The Page in square cells, each with its ink, to find what hangs together without looking at each pixel again. */
private class InkCells(
    private val ink: PageInk,
    private val cell: Int,
    private val isMarked: (x: Int, y: Int) -> Boolean,
) {
    private val columns = (ink.width + cell - 1) / cell
    private val rows = (ink.height + cell - 1) / cell
    private val marks = Array(columns * rows) { markIn(it % columns, it / columns) }
    private val waiting = ArrayDeque<Int>()

    val indices: IntRange get() = marks.indices

    private fun markIn(column: Int, row: Int): Mark? {
        var inked = 0
        var left = Int.MAX_VALUE
        var top = Int.MAX_VALUE
        var right = 0
        var bottom = 0
        for (y in row * cell until minOf((row + 1) * cell, ink.height)) {
            for (x in column * cell until minOf((column + 1) * cell, ink.width)) {
                if (!isMarked(x, y)) continue
                inked++
                left = minOf(left, x)
                top = minOf(top, y)
                right = maxOf(right, x + 1)
                bottom = maxOf(bottom, y + 1)
            }
        }
        return if (inked == 0) null else Mark(IntRect(left, top, right, bottom), inked)
    }

    /** Takes the mark that has ink in cell [start], with every cell it reaches. Null if there is none, or none left. */
    fun takeMarkAt(start: Int): Mark? {
        var box = marks[start]?.box ?: return null
        var inked = 0
        waiting += start
        while (waiting.isNotEmpty()) {
            val at = waiting.removeLast()
            val part = marks[at] ?: continue
            marks[at] = null
            box = box.around(part.box)
            inked += part.inked
            for (row in maxOf(at / columns - 1, 0)..minOf(at / columns + 1, rows - 1)) {
                for (column in maxOf(at % columns - 1, 0)..minOf(at % columns + 1, columns - 1)) {
                    waiting += row * columns + column
                }
            }
        }
        return Mark(box, inked)
    }
}

/**
 * The punch holes among [marks]: at least two solid discs of a hole's size, one size, near a side of the Page and in
 * line with it, well apart. One alone could be anything. One with anything on it, such as a number in a filled circle,
 * is none.
 */
private fun PageInk.punchHoles(marks: List<Mark>): Set<Mark> {
    val discs = marks.filter { isDisc(it) }
    return discs.filterTo(mutableSetOf()) { disc -> discs.any { arePunchedTogether(disc.box, it.box) } }
}

private fun PageInk.isDisc(mark: Mark): Boolean {
    val size = maxOf(mark.box.width, mark.box.height)
    val isRound = abs(mark.box.width - mark.box.height) <= size * OUT_OF_ROUND + 1
    return isRound && size in pixels(SMALLEST_HOLE)..pixels(LARGEST_HOLE) &&
        mark.inked / (mark.box.width * mark.box.height).toFloat() in LEAST_DISC_FILL..MOST_DISC_FILL &&
        isOneLevel(mark.box)
}

/** True when the disc in [box] has nothing on it, lighter or darker. Its rim, where it fades, doesn't count. */
private fun PageInk.isOneLevel(box: IntRect): Boolean {
    val radius = minOf(box.width, box.height) / 2f - pixels(RIM)
    var darkest = Int.MAX_VALUE
    var lightest = 0
    for (y in box.top until box.bottom) {
        for (x in box.left until box.right) {
            val across = x + HALF - (box.left + box.right) / 2f
            val down = y + HALF - (box.top + box.bottom) / 2f
            if (across * across + down * down > radius * radius) continue
            darkest = minOf(darkest, level(x, y))
            lightest = maxOf(lightest, level(x, y))
        }
    }
    return lightest - darkest <= MOST_UNEVEN
}

private const val RIM = 2f
private const val HALF = 0.5f

/** The most that the levels in a hole differ: a few times the noise of a scan. */
private const val MOST_UNEVEN = 32

private fun PageInk.arePunchedTogether(one: IntRect, other: IntRect): Boolean {
    val across = abs(one.center.x - other.center.x)
    val down = abs(one.center.y - other.center.y)
    val atSide = minOf(one.center.x, width - one.center.x) <= pixels(FROM_SIDE)
    val atEnd = minOf(one.center.y, height - one.center.y) <= pixels(FROM_SIDE)
    val inLine = (atSide && across <= pixels(OUT_OF_LINE) && down >= pixels(APART)) ||
        (atEnd && down <= pixels(OUT_OF_LINE) && across >= pixels(APART))
    return inLine && abs(one.width - other.width) <= pixels(OUT_OF_LINE)
}

private const val SMALLEST_HOLE = 12f
private const val LARGEST_HOLE = 30f
private const val FROM_SIDE = 50f
private const val APART = 100f
private const val OUT_OF_LINE = 4f
private const val OUT_OF_ROUND = 0.15f

/** How much of its square a disc fills: about pi / 4. */
private const val LEAST_DISC_FILL = 0.72f
private const val MOST_DISC_FILL = 0.88f

private fun IntRect.around(other: IntRect) =
    IntRect(minOf(left, other.left), minOf(top, other.top), maxOf(right, other.right), maxOf(bottom, other.bottom))

private fun IntRect.holds(other: IntRect) = around(other) == this

/** How far apart the two are, along the axis on which they are furthest apart; 0 when they touch. */
private fun IntRect.gapTo(other: IntRect): Int = maxOf(
    maxOf(other.left - right, left - other.right),
    maxOf(other.top - bottom, top - other.bottom),
    0,
)
