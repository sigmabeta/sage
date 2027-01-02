package net.sigmabeta.sage.pdf

import kotlin.math.abs

/**
 * Clears the dark edges that a scanner leaves where the paper ended: a solid band or wedge along a side of the
 * Page. It must be safe to lose, so a band stays when
 *
 * - it reaches further into the Page than [DEEPEST];
 * - it is no darker than a grey that could be printed;
 * - anything at all is on it that is lighter or darker than the band beside it;
 * - much of it runs on into the Page, as staff lines do that go up to it.
 *
 * What sticks out of a band, as a digit that touches it, is left where it is.
 */
internal fun PageInk.clearScanEdges() {
    val across = pixels(DEEPEST).coerceAtMost(width)
    val down = pixels(DEEPEST).coerceAtMost(height)
    val sides = listOf(
        PageSide(this, lines = height, depth = across) { line, depth -> depth to line },
        PageSide(this, lines = height, depth = across) { line, depth -> width - 1 - depth to line },
        PageSide(this, lines = width, depth = down) { line, depth -> line to depth },
        PageSide(this, lines = width, depth = down) { line, depth -> line to height - 1 - depth },
    )
    sides.forEach { it.clearBands() }
}

/** The furthest a scan's edge reaches into the Page, in [PageInk.unit]s: about 2 cm of Letter paper. */
private const val DEEPEST = 60f

/** A side of a Page: [lines] of pixels that go into the Page from it, each looked at up to [depth] pixels in. */
private class PageSide(
    private val ink: PageInk,
    private val lines: Int,
    private val depth: Int,
    private val at: (line: Int, depth: Int) -> Pair<Int, Int>,
) {
    /** How far the dark goes in from the side on each line: 0 without any, and [depth] when it goes on past that. */
    private val runs = IntArray(lines)

    /** The lines whose dark has something on it. */
    private val isPrinted = BooleanArray(lines)

    private fun level(line: Int, depth: Int): Int = at(line, depth).let { (x, y) -> ink.level(x, y) }

    private fun isInk(line: Int, depth: Int): Boolean = at(line, depth).let { (x, y) -> ink.isInk(x, y) }

    fun clearBands() {
        for (line in 0 until lines) look(line)
        bands().forEach { band ->
            val depths = depthsOf(band)
            if (isSafeToLose(band, depths)) clear(band, depths)
        }
    }

    private fun look(line: Int) {
        val slack = ink.pixels(SLACK).coerceAtMost(depth - 1)
        val start = (0..slack).firstOrNull { isInk(line, it) } ?: return
        var end = start
        var lightest = 0
        while (end < depth && isInk(line, end)) {
            val level = level(line, end)
            // The outermost pixels can be half off the scan.
            if (end > start + slack) {
                if (level < lightest - CONTRAST) isPrinted[line] = true
                lightest = maxOf(lightest, level)
            }
            end++
        }
        runs[line] = end
    }

    /** Stretches of lines that are dark at the side, long enough to be a scan's edge. */
    private fun bands(): List<IntRange> {
        val found = mutableListOf<IntRange>()
        var start = -1
        var last = -1
        for (line in 0..lines) {
            val isOver = line == lines || (start >= 0 && line - last > ink.pixels(SLACK))
            if (isOver && start >= 0) {
                if (last - start + 1 >= ink.pixels(SHORTEST)) found += start..last
                start = -1
            }
            if (line < lines && runs[line] > 0) {
                if (start < 0) start = line
                last = line
            }
        }
        return found
    }

    /** How deep the band usually is around each of its lines, by those that don't run on; 0 where none is near. */
    private fun depthsOf(band: IntRange): IntArray {
        val near = ink.pixels(NEAR)
        return IntArray(band.last - band.first + 1) { i ->
            val line = band.first + i
            usualAround(line, near, band).takeIf { it > 0 } ?: usualAround(line, depth + near, band)
        }
    }

    private fun usualAround(line: Int, reach: Int, band: IntRange): Int {
        val around = maxOf(line - reach, band.first)..minOf(line + reach, band.last)
        val ending = around.map { runs[it] }.filter { it < depth }.sorted()
        return if (ending.isEmpty()) 0 else ending[ending.size / 2]
    }

    private fun isSafeToLose(band: IntRange, depths: IntArray): Boolean {
        // In a corner the other side's edge runs on along this one.
        val lines = band.filter { it in depth until this.lines - depth }
        val runningOn = lines.count { runs[it] >= depth }
        return lines.isNotEmpty() && depths.all { it > 0 } && runningOn <= lines.size * MOST_RUNNING_ON &&
            band.none { hasPrint(it, band, depths) }
    }

    /** True when something may be printed on [line] of the band, or the band is too light to tell. */
    private fun hasPrint(line: Int, band: IntRange, depths: IntArray): Boolean {
        val bandDepth = depths[line - band.first]
        val isOdd = runs[line] < depth && (isPrinted[line] || resumes(line, bandDepth))
        val isLight = bandDepth > ink.pixels(THIN) && level(line, bandDepth / 2) > LIGHTEST
        return isOdd || isLight || differsAlong(line, band, depths)
    }

    /** True when [line] is light and then dark again within the band's [bandDepth]. */
    private fun resumes(line: Int, bandDepth: Int): Boolean =
        (runs[line] + ink.pixels(SLACK) until bandDepth - 1).any { isInk(line, it) }

    /** True when the band is darker or lighter a little further along, as at the strokes of a digit. */
    private fun differsAlong(line: Int, band: IntRange, depths: IntArray): Boolean {
        val other = line + ink.pixels(ALONG)
        if (other > band.last) return false
        // Not where the band fades out, which isn't at the same depth on every line.
        val end = minOf(depths[line - band.first], depths[other - band.first]) - ink.pixels(ALONG)
        return (ink.pixels(SLACK) until end).any { abs(level(line, it) - level(other, it)) > CONTRAST }
    }

    private fun clear(band: IntRange, depths: IntArray) {
        for (line in band) {
            val usual = depths[line - band.first]
            // One pixel more: where the dark fades out.
            clear(line, end = (if (runs[line] <= usual + ink.pixels(SLACK)) runs[line] else usual) + 1)
        }
    }

    /** Clears [line] up to [end], and what fades past that: it would be a faint line along the whole band. */
    private fun clear(line: Int, end: Int) {
        for (depth in 0 until minOf(end + ink.pixels(FADE), depth)) {
            if (depth < end || !isInk(line, depth)) at(line, depth).let { (x, y) -> ink.clear(x, y) }
        }
    }

    private companion object {
        /** In units: what may be light at the very side, or between two parts of a band. */
        const val SLACK = 2f

        /** In units: the least length of a band. */
        const val SHORTEST = 63f

        /** In units: how far a band's fading goes past its ink. */
        const val FADE = 3f

        /** In units: how far along the band its usual depth is taken from. More than a large digit is high. */
        const val NEAR = 40f

        /** In units: how far along two lines are compared. About the stroke of a digit. */
        const val ALONG = 3f

        /** How much two pixels of a band differ, in levels, when something is printed there: more than noise. */
        const val CONTRAST = 32

        /** The lightest level of a scan's edge. On a lighter grey, small print is too close to it to be told. */
        const val LIGHTEST = 96

        /** In units: a band this thin has no room for print that the space around the ink doesn't keep. */
        const val THIN = 6f

        /** The part of a band's lines that may run on into the Page. */
        const val MOST_RUNNING_ON = 0.05f
    }
}
