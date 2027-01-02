package net.sigmabeta.sage.pdf

import net.sigmabeta.sage.pdf.MadeUpPage.BOTTOM
import net.sigmabeta.sage.pdf.MadeUpPage.HEIGHT
import net.sigmabeta.sage.pdf.MadeUpPage.LEFT
import net.sigmabeta.sage.pdf.MadeUpPage.RIGHT
import net.sigmabeta.sage.pdf.MadeUpPage.TOP
import net.sigmabeta.sage.pdf.MadeUpPage.WIDTH
import net.sigmabeta.sage.pdf.MadeUpPage.onPaper
import net.sigmabeta.sage.pdf.MadeUpPage.scan
import net.sigmabeta.sage.pdf.MadeUpPage.score
import net.sigmabeta.sage.pdf.MadeUpPage.text
import net.sigmabeta.sage.pdf.MadeUpPage.typeset
import java.awt.BasicStroke
import java.awt.Color
import java.awt.Font
import java.awt.Graphics2D
import java.awt.Polygon
import java.awt.geom.Line2D
import java.util.Random
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The blank margins of one rendered Page. */
class MarginsOfPageTest {
    private val grey = Color(215, 215, 215)
    private val yellow = Color(240, 222, 170)

    /** Asserts the margins end just short of ink with these edges, in points, and never past them. */
    private fun assertTrimmedTo(
        argb: IntArray,
        left: Int = LEFT,
        top: Int = TOP,
        right: Int = RIGHT,
        bottom: Int = BOTTOM,
        what: String = "",
    ) {
        val margins = assertNotNull(marginsOf(argb, WIDTH), "$what: taken for a blank Page")
        val spare = mapOf(
            "left" to left - margins.left * WIDTH,
            "top" to top - margins.top * HEIGHT,
            "right" to (1 - margins.right) * WIDTH - right,
            "bottom" to (1 - margins.bottom) * HEIGHT - bottom,
        )
        for ((side, points) in spare) {
            val edge = mapOf("left" to left, "top" to top, "right" to WIDTH - right, "bottom" to HEIGHT - bottom)
            val least = minOf(LEAST_SPARE, edge.getValue(side).toFloat())
            assertTrue(points in least - 0.5f..MOST_SPARE, "$what: $points points are left at the $side, of $spare")
        }
    }

    @Test
    fun `a typeset Page is trimmed to its ink`() = assertTrimmedTo(typeset())

    @Test
    fun `a typeset Page on a white background is trimmed to its ink`() = assertTrimmedTo(onPaper(Color.WHITE))

    @Test
    fun `scans on white, grey and yellow paper are trimmed to their ink`() {
        listOf(Color.WHITE, grey, yellow).forEach { paper ->
            assertTrimmedTo(scan(paper), what = "$paper")
            assertTrimmedTo(scan(paper) { score(ink = Color(110, 110, 110)) }, what = "faint ink on $paper")
        }
    }

    @Test
    fun `specks do not count`() {
        val random = Random(3L)
        val dusty: Graphics2D.() -> Unit = {
            score()
            repeat(12) { fillOval(10 + random.nextInt(50), 20 + it * 60, 2, 2) }
            repeat(4) { fillRect(560 + random.nextInt(40), 50 + it * 170, 1, 2) }
        }
        assertTrimmedTo(typeset(dusty), what = "typeset")
        assertTrimmedTo(scan(grey, draw = dusty), what = "scan")
    }

    @Test
    fun `a dot beside the music counts`() {
        val dotted: Graphics2D.() -> Unit = {
            score()
            fillOval(RIGHT + 8, TOP + 8, 2, 2)
        }
        assertTrimmedTo(typeset(dotted), right = RIGHT + 10)
    }

    @Test
    fun `dark scan edges do not count`() {
        val edges = mapOf<String, Graphics2D.() -> Unit>(
            "left" to { fillRect(0, 0, 25, HEIGHT) },
            "bottom" to { fillRect(0, HEIGHT - 18, WIDTH, 18) },
            "all four" to {
                fillRect(0, 0, 25, HEIGHT)
                fillRect(WIDTH - 12, 0, 12, HEIGHT)
                fillRect(0, 0, WIDTH, 14)
                fillRect(0, HEIGHT - 30, WIDTH, 30)
            },
            "a wedge" to { fillPolygon(Polygon(intArrayOf(0, 30, 0), intArrayOf(0, 0, HEIGHT), 3)) },
            "half a side" to { fillRect(WIDTH - 15, 300, 15, 400) },
        )
        for ((name, edge) in edges) {
            val dark: Graphics2D.() -> Unit = {
                score()
                color = Color(25, 25, 25)
                edge()
            }
            assertTrimmedTo(scan(grey, draw = dark), what = name)
            assertTrimmedTo(onPaper(Color.WHITE, dark), what = "$name, clean")
        }
    }

    @Test
    fun `a dark scan edge on shaded paper does not count`() {
        // Few rows of bare paper are left beside it in the cells that the paper's brightness is read in.
        for (deep in listOf(13, 15, 17, 19)) {
            val edge: Graphics2D.() -> Unit = {
                score()
                color = Color(25, 25, 25)
                fillRect(0, HEIGHT - deep, WIDTH, deep)
            }
            assertTrimmedTo(scan(grey, shade = 70, draw = edge), what = "$deep deep")
        }
    }

    @Test
    fun `a scan edge that fades out does not count`() {
        val fading: Graphics2D.() -> Unit = {
            score()
            color = Color(25, 25, 25)
            fillRect(0, 0, 20, HEIGHT)
            listOf(140, 60, 28, 26, 24).forEachIndexed { i, alpha ->
                color = Color(0, 0, 0, alpha)
                fillRect(20 + i, 0, 1, HEIGHT)
            }
        }
        assertTrimmedTo(onPaper(Color.WHITE, fading), what = "clean")
        assertTrimmedTo(scan(grey, draw = fading), what = "scanned")
    }

    @Test
    fun `a dark band that is printed on counts`() {
        val banner: Graphics2D.() -> Unit = {
            score()
            color = Color(30, 30, 30)
            fillRect(0, 0, WIDTH, 40)
            color = Color.WHITE
            font = font.deriveFont(20f)
            drawString("NOCTURNE FOR NOBODY", 180, 28)
        }
        val margins = assertNotNull(marginsOf(onPaper(Color.WHITE, banner), WIDTH))
        assertEquals(0f, margins.top)
    }

    @Test
    fun `a tinted panel with words on it counts`() {
        val panel: Graphics2D.() -> Unit = {
            score()
            color = Color(150, 150, 150)
            fillRect(0, 0, 50, HEIGHT)
            repeat(40) { text("words", 8, 20 + it * 19, size = 11) }
        }
        val margins = assertNotNull(marginsOf(onPaper(Color.WHITE, panel), WIDTH))
        assertTrue(margins.left * WIDTH <= 8, "${margins.left}")
    }

    /** Asserts that a Page's [side] is trimmed by no more than [most] points, on white and as a scan. */
    private fun assertKept(what: String, most: Int, side: (PageMargins) -> Float, draw: Graphics2D.() -> Unit) {
        val pages = mapOf("clean" to onPaper(Color.WHITE, draw), "scanned" to scan(Color(235, 235, 235), draw = draw))
        for ((kind, argb) in pages) {
            val margins = assertNotNull(marginsOf(argb, WIDTH), "$what, $kind")
            assertTrue(side(margins) <= most, "$what, $kind: ${side(margins)} points are cut off")
        }
    }

    @Test
    fun `a number anywhere on a band at the top counts`() {
        val bands = listOf(Color(150, 150, 150), Color(90, 90, 90), Color(25, 25, 25))
        for (band in bands) {
            val print = if (band.red == 25) Color.WHITE else Color.BLACK
            for (x in listOf(2, 30, 300, 590)) {
                assertKept("a number at $x on ${band.red}", most = 0, { it.top * HEIGHT }) {
                    score()
                    color = band
                    fillRect(0, 0, WIDTH, 40)
                    text("12", x, 26, size = 11)
                    color = print
                    drawString("12", x, 26)
                }
            }
        }
    }

    /** A band over all of the top, [deep] points, with [print] on it. */
    private fun band(grey: Int, deep: Int = 40, print: Graphics2D.() -> Unit): Graphics2D.() -> Unit = {
        score()
        color = Color(grey, grey, grey)
        fillRect(0, 0, WIDTH, deep)
        print()
    }

    @Test
    fun `a number at the very edge of a dark band counts`() =
        assertKept("a number at the edge", most = 0, { it.top * HEIGHT }, band(grey = 90) { text("II", 300, 9, 12) })

    @Test
    fun `lines all along a dark band count`() {
        for ((grey, lines) in listOf(25 to Color.WHITE, 90 to Color.BLACK)) {
            val staff = band(grey) {
                color = lines
                repeat(5) { fillRect(0, 11 + it * 5, WIDTH, 1) }
            }
            assertKept("a staff on $grey", most = 1, { it.top * HEIGHT }, staff)
        }
    }

    @Test
    fun `a pale number on a grey band counts`() {
        val pale = band(grey = 150) {
            color = Color(128, 128, 128)
            font = Font(Font.SANS_SERIF, Font.PLAIN, 14)
            drawString("12", 300, 28)
        }
        assertKept("a pale number", most = 0, { it.top * HEIGHT }, pale)
    }

    @Test
    fun `a number on a dark tab at the side counts`() {
        for (y in listOf(0, 200, HEIGHT - 80)) {
            assertKept("a tab at $y", most = 10, { it.right * WIDTH }) {
                score()
                color = Color.BLACK
                fillRect(WIDTH - 30, y, 30, 80)
                text("3", WIDTH - 20, y + 46, size = 14)
                color = Color.WHITE
                drawString("3", WIDTH - 20, y + 46)
            }
        }
    }

    @Test
    fun `a digit that touches a dark scan edge counts`() {
        for (size in listOf(8, 12, 30)) {
            for (digit in listOf("1", "4", "7", "0")) {
                for (baseline in listOf(45, 400)) {
                    val touching: Graphics2D.() -> Unit = {
                        score()
                        color = Color(25, 25, 25)
                        fillRect(0, 0, 20, HEIGHT)
                        text(digit, 19, baseline, size)
                    }
                    assertKept("$digit of $size at $baseline", most = 20, { it.left * WIDTH }, touching)
                    // The edge itself still goes.
                    assertTrue(assertNotNull(marginsOf(onPaper(Color.WHITE, touching), WIDTH)).left * WIDTH > 5)
                }
            }
        }
    }

    @Test
    fun `punch holes do not count`() {
        val punched: Graphics2D.() -> Unit = {
            score()
            listOf(90, 387, 684).forEach { fillOval(20, it, 20, 20) }
        }
        assertTrimmedTo(scan(grey, draw = punched))
    }

    @Test
    fun `one round mark by itself counts`() {
        val marked: Graphics2D.() -> Unit = {
            score()
            fillOval(20, 300, 20, 20)
        }
        assertTrimmedTo(typeset(marked), left = 20)
    }

    /** Two discs in line at the left, 20 points from the side, as punch holes are, each with something on it. */
    private fun numberedDiscs(
        disc: Color,
        print: Color,
        size: Int,
        first: String,
        second: String,
    ): Graphics2D.() -> Unit = {
        score()
        for ((text, y) in listOf(first to 150, second to 400)) {
            color = disc
            fillOval(20, y, 20, 20)
            color = print
            font = Font(Font.SANS_SERIF, Font.PLAIN, size)
            drawString(text, 30 - fontMetrics.stringWidth(text) / 2, y + 10 + size / 3)
        }
    }

    @Test
    fun `numbers and letters in filled circles count`() {
        val discs = mapOf(
            "white numbers on black" to numberedDiscs(Color.BLACK, Color.WHITE, 12, "1", "2"),
            "small white numbers on black" to numberedDiscs(Color.BLACK, Color.WHITE, 7, "1", "2"),
            "rehearsal marks" to numberedDiscs(Color.BLACK, Color.WHITE, 14, "A", "B"),
            "black numbers on grey" to numberedDiscs(Color(150, 150, 150), Color.BLACK, 12, "1", "2"),
            "black numbers on dark grey" to numberedDiscs(Color(90, 90, 90), Color.BLACK, 12, "1", "2"),
        )
        for ((name, draw) in discs) {
            assertTrimmedTo(typeset(draw), left = 20, what = name)
            assertTrimmedTo(scan(Color(235, 235, 235), draw = draw), left = 20, what = "$name, scanned")
        }
    }

    @Test
    fun `a skewed scan keeps its corners`() {
        val turn = Math.toRadians(2.0)
        val skewed: Graphics2D.() -> Unit = {
            rotate(turn, WIDTH / 2.0, HEIGHT / 2.0)
            score()
        }
        // The corners of the score, turned about the middle of the Page.
        val corners = listOf(LEFT to TOP, RIGHT to TOP, LEFT to BOTTOM, RIGHT to BOTTOM).map { (x, y) ->
            val across = x - WIDTH / 2.0
            val down = y - HEIGHT / 2.0
            (WIDTH / 2.0 + across * Math.cos(turn) - down * Math.sin(turn)).toInt() to
                (HEIGHT / 2.0 + across * Math.sin(turn) + down * Math.cos(turn)).toInt()
        }
        assertTrimmedTo(
            scan(yellow, draw = skewed),
            left = corners.minOf { it.first },
            top = corners.minOf { it.second },
            right = corners.maxOf { it.first },
            bottom = corners.maxOf { it.second },
        )
    }

    @Test
    fun `ink near an edge keeps that edge`() {
        val wide: Graphics2D.() -> Unit = {
            score()
            stroke = BasicStroke(0.6f)
            repeat(5) { drawLine(LEFT, 400 + it * 6, WIDTH, 400 + it * 6) }
        }
        assertTrimmedTo(typeset(wide), right = WIDTH, what = "typeset")
        assertTrimmedTo(scan(grey, draw = wide), right = WIDTH, what = "scan")
    }

    @Test
    fun `a Page cropped at its first barline keeps the music`() {
        val cropped: Graphics2D.() -> Unit = {
            translate(-LEFT, 0)
            score()
            translate(LEFT, 0)
            fillRect(0, TOP, 1, BOTTOM - TOP)
        }
        assertEquals(0f, assertNotNull(marginsOf(typeset(cropped), WIDTH)).left)
        assertEquals(0f, assertNotNull(marginsOf(scan(grey, draw = cropped), WIDTH)).left)
    }

    @Test
    fun `staff lines that run into a dark scan edge are kept`() {
        val bound: Graphics2D.() -> Unit = {
            score()
            stroke = BasicStroke(0.6f)
            repeat(5) { drawLine(10, 400 + it * 6, LEFT, 400 + it * 6) }
            color = Color(25, 25, 25)
            fillRect(0, 0, 20, HEIGHT)
        }
        val margins = assertNotNull(marginsOf(scan(grey, draw = bound), WIDTH))
        assertTrue(margins.left * WIDTH in 5f..20f, "${margins.left}")
    }

    @Test
    fun `a page number alone at the foot counts`() {
        for (number in listOf("1", "7", "412")) {
            val numbered: Graphics2D.() -> Unit = {
                score()
                text(number, 300, 760, size = 8)
            }
            assertTrimmedTo(typeset(numbered), bottom = 760, what = "typeset $number")
            assertTrimmedTo(scan(grey, draw = numbered), bottom = 760, what = "scanned $number")
        }
    }

    @Test
    fun `a note on ledger lines above the staff counts`() {
        val high: Graphics2D.() -> Unit = {
            score()
            stroke = BasicStroke(0.6f)
            repeat(6) { drawLine(300, TOP - 60 + it * 6, 312, TOP - 60 + it * 6) }
            fillOval(302, TOP - 63, 8, 6)
        }
        assertTrimmedTo(typeset(high), top = TOP - 63)
    }

    /** A line of 0.4 points, half as dark as ink is, half on one row of pixels and half on the next: 10% on each. */
    private fun Graphics2D.pencil(x1: Double, y1: Double, x2: Double, y2: Double) {
        color = Color(0, 0, 0, 128)
        stroke = BasicStroke(0.4f)
        draw(Line2D.Double(x1, y1, x2, y2))
    }

    @Test
    fun `faint thin lines beyond the music count`() {
        val marks = mapOf<String, Graphics2D.() -> Unit>(
            "a level line" to { pencil(200.0, 750.0, 260.0, 750.0) },
            "a hairpin" to {
                pencil(200.0, 746.0, 260.0, 742.0)
                pencil(200.0, 746.0, 260.0, 750.0)
            },
            "a slash" to { pencil(200.0, 720.0, 230.0, 750.0) },
        )
        for ((name, mark) in marks) {
            val marked: Graphics2D.() -> Unit = {
                score()
                mark()
            }
            assertTrimmedTo(typeset(marked), bottom = 750, what = name)
            for (paper in listOf(Color.WHITE, grey, yellow)) {
                assertTrimmedTo(scan(paper, draw = marked), bottom = 750, what = "$name on $paper")
            }
        }
    }

    @Test
    fun `noise and shadows do not count`() {
        for (noise in listOf(1, 3, 5)) {
            assertTrimmedTo(scan(grey, noise = noise), what = "noise of $noise")
        }
        assertTrimmedTo(scan(grey, shade = 60), what = "shaded")
        val creased: Graphics2D.() -> Unit = {
            // A wide, soft shadow down the Page, as of a fold.
            for (x in 0 until 40) {
                color = Color(0, 0, 0, 14 - abs(x - 20) * 14 / 20)
                fillRect(20 + x, 0, 1, HEIGHT)
            }
            score()
        }
        assertTrimmedTo(scan(grey, draw = creased), what = "a soft shadow")
    }

    @Test
    fun `a blank Page has no margins to give`() {
        assertNull(marginsOf(typeset {}, WIDTH))
        assertNull(marginsOf(scan(grey) {}, WIDTH))
        assertNull(marginsOf(scan(yellow) { fillRect(0, 0, 20, HEIGHT) }, WIDTH), "only a scan edge")
    }

    @Test
    fun `a picture that fills the Page keeps every edge`() {
        assertEquals(PageMargins.None, marginsOf(onPaper(Color(60, 80, 50)) {}, WIDTH))
    }

    private companion object {
        /** In points: what must be left around the ink, and the most that may be. */
        const val LEAST_SPARE = 5f
        const val MOST_SPARE = 16f
    }
}
