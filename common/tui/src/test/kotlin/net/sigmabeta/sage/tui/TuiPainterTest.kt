package net.sigmabeta.sage.tui

import com.github.ajalt.mordant.rendering.AnsiLevel
import com.github.ajalt.mordant.terminal.PrintRequest
import com.github.ajalt.mordant.terminal.Terminal
import com.github.ajalt.mordant.terminal.TerminalInfo
import com.github.ajalt.mordant.terminal.TerminalInterface
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class TuiPainterTest {

    private val output = RecordingTerminalInterface()
    private val terminal = Terminal(terminalInterface = output)
    private val painter = TuiPainter(terminal)

    private val home = "\u001b[H"
    private val clearLine = "\u001b[K"
    private val clearRest = "\u001b[0J"

    @Test
    fun `payload writes home every line erased and clears below`() {
        assertEquals(
            "$home" + "alpha$clearLine\r\nbb$clearLine\r\nccc$clearLine$clearRest",
            painter.payload("alpha\nbb\nccc"),
        )
    }

    @Test
    fun `payload for an empty frame is one empty line then erase below`() {
        assertEquals(home + clearLine + clearRest, painter.payload(""))
    }

    @Test
    fun `an unchanged frame is not repainted`() {
        assertTrue(painter.paint("same"), "the first paint writes")
        assertFalse(painter.paint("same"), "an identical frame must not repaint")
        assertTrue(painter.paint("different"), "a changed frame repaints")
        assertEquals(
            painter.payload("same") + painter.payload("different"),
            output.written.toString(),
        )
    }

    @Test
    fun `paint writes the payload raw so markup brackets stay data`() {
        val frame = "[red]plain[/red]"

        painter.paint(frame)

        assertEquals(painter.payload(frame), output.written.toString())
    }

    @Test
    fun `enter takes the alternate screen hides the cursor and resets the frame`() {
        painter.enter()
        assertEquals("\u001b[?1049h\u001b[?25l", output.written.toString())
        assertTrue(painter.paint("same"))

        output.written.clear()
        painter.enter()
        assertEquals("\u001b[?1049h\u001b[?25l", output.written.toString())
        assertTrue(painter.paint("same"), "re-entering redraws the same frame")
    }

    @Test
    fun `leave shows the cursor restores the screen and resets the frame`() {
        painter.enter()
        painter.paint("same")
        output.written.clear()

        painter.leave()

        assertEquals("\u001b[?25h\u001b[?1049l", output.written.toString())
        assertTrue(painter.paint("same"), "leaving resets the last frame")
    }

    private class RecordingTerminalInterface : TerminalInterface {
        val written = StringBuilder()

        override fun info(
            ansiLevel: AnsiLevel?,
            hyperlinks: Boolean?,
            outputInteractive: Boolean?,
            inputInteractive: Boolean?,
        ): TerminalInfo = TerminalInfo(
            ansiLevel = AnsiLevel.TRUECOLOR,
            ansiHyperLinks = false,
            outputInteractive = true,
            inputInteractive = true,
            supportsAnsiCursor = true,
        )

        override fun completePrintRequest(request: PrintRequest) {
            written.append(request.text)
            if (request.trailingLinebreak) written.append('\n')
        }

        override fun readLineOrNull(hideInput: Boolean): String? = null
    }
}
