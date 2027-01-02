package net.sigmabeta.sage.pdf

/**
 * Clears the dark edges that a scanner leaves where the paper ended: a solid band or wedge along a side of the
 * Page. It must be safe to lose, so a band stays when
 *
 * - it reaches further into the Page than [DEEPEST];
 * - something is printed on it, lighter or darker than it is;
 * - much of it runs on into the Page, as staff lines do that go up to it.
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

    /** How deep the band is at each of its lines, by the lines around it that don't run on; 0 where none is near. */
    private fun depthsOf(band: IntRange): IntArray {
        val near = ink.pixels(NEAR)
        return IntArray(band.last - band.first + 1) { i ->
            val line = band.first + i
            deepestAround(line, near, band).takeIf { it > 0 } ?: deepestAround(line, depth + near, band)
        }
    }

    private fun deepestAround(line: Int, reach: Int, band: IntRange): Int {
        val around = maxOf(line - reach, band.first)..minOf(line + reach, band.last)
        return around.maxOf { if (runs[it] < depth) runs[it] else 0 }
    }

    private fun isSafeToLose(band: IntRange, depths: IntArray): Boolean {
        // In a corner the other side's edge runs on along this one.
        val lines = band.filter { it in depth until this.lines - depth }
        val runningOn = lines.count { runs[it] >= depth }
        val printed = lines.count { isPrinted[it] || resumes(it, depths[it - band.first]) }
        return lines.isNotEmpty() && depths.all { it > 0 } &&
            runningOn <= lines.size * MOST_ODD && printed <= lines.size * MOST_ODD
    }

    /** True when [line] is light and then dark again within the band's [bandDepth]. */
    private fun resumes(line: Int, bandDepth: Int): Boolean =
        (runs[line] + ink.pixels(SLACK) until bandDepth - 1).any { isInk(line, it) }

    private fun clear(band: IntRange, depths: IntArray) {
        for (line in band) {
            // One pixel more: where the dark fades out.
            val end = minOf(runs[line], depths[line - band.first]) + 1
            for (depth in 0 until minOf(end, depth)) at(line, depth).let { (x, y) -> ink.clear(x, y) }
        }
    }

    private companion object {
        /** In units: what may be light at the very side, or between two parts of a band. */
        const val SLACK = 2f

        /** In units: the least length of a band. */
        const val SHORTEST = 63f

        /** In units: how far along the band its depth is compared. */
        const val NEAR = 10f

        /** How much darker than the band's lightest, in levels, a pixel further in is when it is printed on it. */
        const val CONTRAST = 50

        /** The part of a band's lines that may be odd. */
        const val MOST_ODD = 0.05f
    }
}
