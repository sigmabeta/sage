package net.sigmabeta.sage.pdf

import java.awt.BasicStroke
import java.awt.Color
import java.awt.Font
import java.awt.Graphics2D
import java.awt.RenderingHints
import java.awt.image.BufferedImage
import java.util.Random
import kotlin.math.roundToInt

/** Made-up Pages of music, drawn at a pixel per point on US Letter: what the margins are looked for in. */
internal object MadeUpPage {
    const val WIDTH = 612
    const val HEIGHT = 792

    /** Where [score] has its ink, in points. */
    const val LEFT = 90
    const val TOP = 100
    const val RIGHT = 520
    const val BOTTOM = 690

    /** Ink on nothing, as a typeset PDF is rendered. */
    fun typeset(draw: Graphics2D.() -> Unit = { score() }): IntArray = page(background = null, draw)

    /** [draw] on [paper]. */
    fun onPaper(paper: Color, draw: Graphics2D.() -> Unit = { score() }): IntArray = page(paper, draw)

    /** A scan of [draw]: [paper] that gets darker by [shade] levels to the right, with [noise] levels of noise. */
    fun scan(
        paper: Color,
        shade: Int = 25,
        noise: Int = 3,
        draw: Graphics2D.() -> Unit = { score() },
    ): IntArray {
        val random = Random(1L)
        return page(paper, draw).also { argb ->
            for (i in argb.indices) {
                val change = (random.nextGaussian() * noise - shade * (i % WIDTH) / WIDTH.toFloat()).roundToInt()
                val colour = Color(argb[i])
                fun level(of: Int) = (of + change).coerceIn(0, 255)
                argb[i] = Color(level(colour.red), level(colour.green), level(colour.blue)).rgb
            }
        }
    }

    /** Staves from [LEFT] to [RIGHT], the first line at [TOP] and the last at [BOTTOM], with a few notes on them. */
    fun Graphics2D.score(ink: Color = Color.BLACK) {
        color = ink
        stroke = BasicStroke(0.6f)
        val staves = 8
        for (staff in 0 until staves) {
            val top = TOP + staff * (BOTTOM - TOP - 24) / (staves - 1)
            for (line in 0 until 5) drawLine(LEFT, top + line * 6, RIGHT - 1, top + line * 6)
            for (note in 1..6) fillOval(LEFT + note * 50, top + 9, 8, 6)
        }
    }

    fun Graphics2D.text(text: String, x: Int, baseline: Int, size: Int) {
        color = Color.BLACK
        font = Font(Font.SANS_SERIF, Font.PLAIN, size)
        drawString(text, x, baseline)
    }

    private fun page(background: Color?, draw: Graphics2D.() -> Unit): IntArray {
        val image = BufferedImage(WIDTH, HEIGHT, BufferedImage.TYPE_INT_ARGB)
        val graphics = image.createGraphics()
        graphics.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
        graphics.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE)
        if (background != null) {
            graphics.color = background
            graphics.fillRect(0, 0, WIDTH, HEIGHT)
        }
        graphics.draw()
        graphics.dispose()
        return image.getRGB(0, 0, WIDTH, HEIGHT, null, 0, WIDTH)
    }
}
