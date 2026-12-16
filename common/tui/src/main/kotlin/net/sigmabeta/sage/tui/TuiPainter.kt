package net.sigmabeta.sage.tui

import com.github.ajalt.mordant.terminal.Terminal

/**
 * Paints one full frame into a terminal. It is separate from the input loop so the byte protocol is
 * testable without a terminal: [enter] takes the alternate screen, [paint] rewrites the frame in
 * place, and [leave] restores the screen the user had before.
 *
 * Clearing only from the cursor down is not enough for a frame-based redraw: a line that got
 * shorter keeps the tail of its old text to the right of where the new line ends. Every line
 * therefore ends with erase-to-end-of-line, and the frame with erase-to-end-of-screen, so no
 * fragment of a larger earlier frame survives.
 *
 * The payload is written with `rawPrint`, never `print`: a name or a log line containing `[...]` is
 * data, and `print` would read it as Mordant markup. The alternate screen keeps the user's
 * scrollback intact and stops a redraw from printing over the shell prompt when the app exits.
 */
class TuiPainter(private val terminal: Terminal) {

    private var last: String? = null

    /** Switches to the alternate screen and hides the cursor. Idempotent. */
    fun enter() {
        terminal.rawPrint(ALTERNATE_SCREEN_ON)
        terminal.cursor.hide()
        last = null
    }

    /**
     * Rewrites [frame], or does nothing when the frame is unchanged — a poll that read no new
     * state must not repaint, or the screen would flicker at the poll rate. Returns whether it
     * wrote anything.
     */
    fun paint(frame: String): Boolean {
        if (frame == last) return false
        last = frame
        terminal.rawPrint(payload(frame))
        return true
    }

    /** Shows the cursor and restores the user's previous screen. Idempotent. */
    fun leave() {
        terminal.cursor.show()
        terminal.rawPrint(ALTERNATE_SCREEN_OFF)
        last = null
    }

    /** The exact bytes a paint writes: home, every line erased, then the rest of the screen. */
    fun payload(frame: String): String {
        val lines = frame.split('\n')
        val b = StringBuilder(HEAD)
        for ((i, line) in lines.withIndex()) {
            b.append(line).append(ERASE_LINE)
            if (i != lines.lastIndex) b.append(CRLF)
        }
        // The cursor now sits at the end of the last painted line, so this also
        // erases that line's tail and every row below the frame.
        b.append(ERASE_BELOW)
        return b.toString()
    }

    private companion object {
        const val CRLF = "\r\n"

        /** Home: move to row 1, column 1. */
        const val HEAD = "\u001b[H"

        /** Erase from the cursor to the end of its line. */
        const val ERASE_LINE = "\u001b[K"

        /** Erase from the cursor to the end of the display. */
        const val ERASE_BELOW = "\u001b[0J"

        /** Enter/leave the alternate screen buffer. */
        const val ALTERNATE_SCREEN_ON = "\u001b[?1049h"
        const val ALTERNATE_SCREEN_OFF = "\u001b[?1049l"
    }
}
